package com.campuslearn.ai.rag.manage;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.rag.search.RagSearchService;
import com.campuslearn.ai.rag.search.api.dto.RagSearchRequest;
import com.campuslearn.ai.rag.search.api.dto.RagSearchResponse;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.RagTestBase;
import com.campuslearn.ai.support.SignedMockMvc;
import com.campuslearn.ai.support.TestEmbeddingModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T2.11 内部文档删除接口契约/集成测试（MockMvc + 真实内部签名过滤器/Redis nonce + 真实 PG test 库）：
 * {@code DELETE /internal/v1/rag/documents/{documentId}}（Implements.md v1.4 §11.7.1）。
 *
 * <p>覆盖：ACTIVE 文档删除后检索不再命中（d.status='ACTIVE' 过滤）、chunk 删除、重复删除幂等、
 * SUPERSEDED 旧版本审计数据保留、不存在文档幂等 200、参数 1001、签名缺失 2010。
 */
@AutoConfigureMockMvc
class RagDocumentDeleteApiContractTest extends RagTestBase {

    private static final String PATH_PREFIX = "/internal/v1/rag/documents/";
    private static final long COURSE_ID = 20001L;
    private static final String QUESTION = "Vue TypeScript 组件通信";
    private static final String TRACE_ID = "trace-doc-delete";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private RagSearchService ragSearchService;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("删除 ACTIVE 文档 → 200 {documentId,deleted:true,deletedAt}；chunk 删除；检索不再命中")
    void deleteActiveDocumentMakesItUnsearchable() throws Exception {
        long documentId = 950000001L;
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, documentId, COURSE_ID, "Vue TypeScript 知识库", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_ID, 0, "组件通信 chunk",
                TestEmbeddingModel.deterministicVector(QUESTION));
        assertEquals(1, searchChunks().size(), "删除前应可检索命中");

        mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH_PREFIX + documentId, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.documentId").value(documentId))
                .andExpect(jsonPath("$.data.deleted").value(true))
                .andExpect(jsonPath("$.data.deletedAt",
                        matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?\\+08:00$")));

        assertEquals("DELETED", jdbcTemplate.queryForObject(
                "SELECT status FROM rag_documents WHERE id = ?", String.class, ragDocumentId));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", ragDocumentId));
        assertTrue(searchChunks().isEmpty(), "删除后检索必须不再命中（§17.4 T+1min SLO）");
    }

    @Test
    @DisplayName("重复删除幂等：两次均 200 + deleted=true，deletedAt 为非空 ISO-8601")
    void repeatedDeleteIsIdempotent() throws Exception {
        long documentId = 950000002L;
        RagDataFixtures.insertDocument(jdbcTemplate, documentId, COURSE_ID, "重复删除文档", "ACTIVE");
        String firstDeletedAt = deleteAndReadDeletedAt(documentId, TRACE_ID + "-1");
        String secondDeletedAt = deleteAndReadDeletedAt(documentId, TRACE_ID + "-2");
        assertFalse(firstDeletedAt.isBlank(), "首次删除 deletedAt 必填");
        assertFalse(secondDeletedAt.isBlank(), "重复删除仍返回 deletedAt（幂等回显）");
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'",
                documentId));
    }

    @Test
    @DisplayName("删除只清 ACTIVE 版本 chunk：SUPERSEDED 旧版本及 chunk 保留供审计")
    void supersededVersionAuditDataRetained() throws Exception {
        long documentId = 950000003L;
        long supersededRagId = RagDataFixtures.insertDocumentVersion(
                jdbcTemplate, documentId, COURSE_ID, "旧版本文档", 1, "SUPERSEDED");
        RagDataFixtures.insertChunk(jdbcTemplate, supersededRagId, COURSE_ID, 0, "旧版本 chunk",
                TestEmbeddingModel.deterministicVector("旧内容"));
        long activeRagId = RagDataFixtures.insertDocumentVersion(
                jdbcTemplate, documentId, COURSE_ID, "新 ACTIVE 文档", 2, "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, activeRagId, COURSE_ID, 0, "当前 chunk",
                TestEmbeddingModel.deterministicVector(QUESTION));

        mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH_PREFIX + documentId, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));

        assertEquals("SUPERSEDED", jdbcTemplate.queryForObject(
                "SELECT status FROM rag_documents WHERE id = ?", String.class, supersededRagId));
        assertEquals(1, countRows("SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", supersededRagId),
                "SUPERSEDED 旧版本 chunk 为审计数据，不清理");
        assertEquals("DELETED", jdbcTemplate.queryForObject(
                "SELECT status FROM rag_documents WHERE id = ?", String.class, activeRagId));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", activeRagId));
    }

    @Test
    @DisplayName("删除不存在的文档幂等 → 200 + deleted=true（不报 3001）")
    void deleteNonexistentDocumentIsIdempotent() throws Exception {
        mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH_PREFIX + 999999999L, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.documentId").value(999999999L))
                .andExpect(jsonPath("$.data.deleted").value(true));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", 999999999L));
    }

    @Test
    @DisplayName("documentId 非法（0/负数/非数字）→ 400 + 1001")
    void invalidDocumentIdReturns1001() throws Exception {
        for (String raw : List.of("0", "-1", "abc")) {
            mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH_PREFIX + raw, TRACE_ID + "-param"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(1001));
        }
    }

    @Test
    @DisplayName("内部签名缺失 → 401 + 2010")
    void unsignedDeleteReturns2010() throws Exception {
        mockMvc.perform(delete(PATH_PREFIX + 950000001L))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------ helpers

    private List<?> searchChunks() {
        RagSearchResponse response = ragSearchService.search(new RagSearchRequest(
                COURSE_ID, QUESTION, 5, 40, true, TRACE_ID + "-search"));
        return response.chunks();
    }

    private String deleteAndReadDeletedAt(long documentId, String traceId) throws Exception {
        String body = mockMvc.perform(SignedMockMvc.signedDelete(signProperties, PATH_PREFIX + documentId, traceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.deleted").value(true))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).path("data").path("deletedAt").asText();
    }
}
