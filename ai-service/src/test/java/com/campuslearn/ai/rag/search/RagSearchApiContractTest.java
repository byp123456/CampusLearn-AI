package com.campuslearn.ai.rag.search;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.RagTestBase;
import com.campuslearn.ai.support.SignedMockMvc;
import com.campuslearn.ai.support.TestEmbeddingModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T2.5 内部检索接口契约测试（MockMvc + 真实内部签名过滤器/Redis nonce + 真实 PG test 库 + Fake embedding）：
 * {@code POST /internal/v1/rag/search}（Implements.md v1.4 §11.6）。
 *
 * <p>覆盖：200 成功结构（chunks 全字段/similarity/traceId 回显）、空结果 200、参数 1001、
 * 签名缺失 2010。
 */
@AutoConfigureMockMvc
class RagSearchApiContractTest extends RagTestBase {

    private static final String SEARCH_PATH = "/internal/v1/rag/search";
    private static final long COURSE_ID = 20001L;
    private static final String QUESTION = "Vue TypeScript 组件通信";
    private static final String TRACE_ID = "trace-search-contract";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("正常检索 200：chunks 字段齐全（chunkId/documentId/courseId/title/chunkNo/content/similarity）、traceId 回显")
    void searchReturnsChunksWithContractFields() throws Exception {
        long documentId = 920000001L;
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, documentId, COURSE_ID, "Vue TypeScript 知识库", "ACTIVE");
        float[] embedding = TestEmbeddingModel.deterministicVector(QUESTION);
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_ID, 0, "组件通信 chunk", embedding);

        MvcResult result = mockMvc.perform(SignedMockMvc.signedPost(signProperties, SEARCH_PATH,
                        objectMapper.writeValueAsBytes(searchBody(COURSE_ID, QUESTION)), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.chunks.length()").value(1))
                .andExpect(jsonPath("$.data.chunks[0].chunkId").isNumber())
                .andExpect(jsonPath("$.data.chunks[0].documentId").value(documentId))
                .andExpect(jsonPath("$.data.chunks[0].courseId").value(COURSE_ID))
                .andExpect(jsonPath("$.data.chunks[0].title").value("Vue TypeScript 知识库"))
                .andExpect(jsonPath("$.data.chunks[0].chunkNo").value(0))
                .andExpect(jsonPath("$.data.chunks[0].content").value("组件通信 chunk"))
                .andExpect(jsonPath("$.data.chunks[0].similarity").value(1.0))
                .andReturn();

        String rawBody = result.getResponse().getContentAsString();
        assertTrue(rawBody.matches("(?s).*\"similarity\":1\\.0000.*"),
                "similarity 必须保留 4 位小数，raw=" + rawBody);
        JsonNode data = objectMapper.readTree(rawBody).path("data");
        assertEquals(documentId, data.path("chunks").get(0).path("documentId").asLong());
        assertEquals(1, data.path("chunks").size());
    }

    @Test
    @DisplayName("无命中返回 200 + 空 chunks（不报错）")
    void emptyResultReturns200WithEmptyChunks() throws Exception {
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, SEARCH_PATH,
                        objectMapper.writeValueAsBytes(searchBody(88888L, "无内容课程")), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.chunks").isArray())
                .andExpect(jsonPath("$.data.chunks.length()").value(0));
    }

    @Test
    @DisplayName("可选参数缺省（topK/efSearch/onShelfOnly）→ 200")
    void optionalParametersDefault() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("courseId", COURSE_ID);
        body.put("query", QUESTION);
        body.put("traceId", TRACE_ID);
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, SEARCH_PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("参数校验失败 → 400 + 1001（courseId/query/topK/efSearch/traceId 非法）")
    void invalidParametersReturn1001() throws Exception {
        assertParamInvalid(withField("courseId", null));
        assertParamInvalid(withField("courseId", 0));
        assertParamInvalid(withField("courseId", -1));
        Map<String, Object> noQuery = validBody();
        noQuery.remove("query");
        assertParamInvalid(noQuery);
        assertParamInvalid(withField("query", ""));
        assertParamInvalid(withField("query", "a".repeat(501)));
        assertParamInvalid(withField("topK", 0));
        assertParamInvalid(withField("topK", 21));
        assertParamInvalid(withField("efSearch", 0));
        assertParamInvalid(withField("efSearch", 1001));
        Map<String, Object> noTrace = validBody();
        noTrace.remove("traceId");
        assertParamInvalid(noTrace);
        assertParamInvalid(withField("traceId", ""));
    }

    @Test
    @DisplayName("内部签名缺失 → 401 + 2010")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(post(SEARCH_PATH)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(validBody())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private Map<String, Object> searchBody(long courseId, String query) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("courseId", courseId);
        body.put("query", query);
        body.put("topK", 5);
        body.put("efSearch", 40);
        body.put("onShelfOnly", true);
        body.put("traceId", TRACE_ID);
        return body;
    }

    private Map<String, Object> validBody() {
        return searchBody(COURSE_ID, QUESTION);
    }

    private Map<String, Object> withField(String field, Object value) {
        Map<String, Object> body = validBody();
        if (value == null) {
            body.remove(field);
        } else {
            body.put(field, value);
        }
        return body;
    }

    private void assertParamInvalid(Map<String, Object> body) throws Exception {
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, SEARCH_PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID + "-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
