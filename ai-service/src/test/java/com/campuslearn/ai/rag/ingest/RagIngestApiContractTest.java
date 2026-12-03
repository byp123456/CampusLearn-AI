package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestAcceptedResponse;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.support.InternalSignTestSupport;
import com.campuslearn.ai.support.RagFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T2.4 内部接口契约测试（MockMvc + 真实内部签名过滤器/Redis nonce + 真实 PG test 库 + Fake embedding）：
 * {@code POST /internal/v1/rag/ingest} 与 {@code GET /internal/v1/rag/ingest/{taskId}}。
 *
 * <p>覆盖：正常入库 200 → 轮询 GET 到 SUCCESS；幂等重放返回原 taskId；参数 1001；
 * 签名失败 2010；任务不存在 3001；taskId 格式非法 1001；DELETED 文档 3001。
 */
@AutoConfigureMockMvc
class RagIngestApiContractTest extends RagIngestIntegrationTestBase {

    private static final String INGEST_PATH = "/internal/v1/rag/ingest";
    private static final String TRACE_ID = "trace-contract-t24";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;

    @Test
    @DisplayName("正常入库 200 → GET 任务 SUCCESS（字段完整）；同 hash 重复调用返回原 taskId")
    void ingestThenQueryTaskStatus() throws Exception {
        long documentId = 910000001L;
        byte[] markdown = utf8(RagFixtures.markdown("Vue TypeScript", "[fixture:api-contract]"));
        server.serve("/kb/vue.md", markdown);
        RagIngestRequest request = ingestRequest(documentId, 810000001L, 20001L, "Vue TypeScript 知识库",
                server.url("/kb/vue.md"), FileType.MARKDOWN, sha256Hex(markdown), 800, 100, TRACE_ID);

        MvcResult postResult = signedPost(request, TRACE_ID)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.taskId", matchesPattern("^rag-[0-9a-f]{32}$")))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andReturn();
        String taskId = readJson(postResult).path("data").path("taskId").asText();

        JsonNode data = awaitTaskStatus(taskId, TRACE_ID);
        assertEquals("SUCCESS", data.path("status").asText(), "任务最终应成功: " + data);
        assertEquals(documentId, data.path("documentId").asLong());
        assertTrue(data.path("failCode").isNull(), "成功任务 failCode 应为 null: " + data);
        assertFalse(data.path("retryable").asBoolean());
        assertTrue(data.path("chunkCount").asInt() > 0, "成功任务 chunkCount>0: " + data);
        assertEquals(1, data.path("version").asInt());
        String updatedAt = data.path("updatedAt").asText();
        assertTrue(updatedAt.matches("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?\\+08:00$"),
                "updatedAt 应为 ISO-8601 带 +08:00 偏移，实际=" + updatedAt);
        assertEquals(data.path("chunkCount").asInt(),
                countRows("SELECT COUNT(*) FROM rag_chunks WHERE course_id = ?", 20001L));

        // AC-M2-03：同 documentId+contentHash 重复调用 → 原 taskId + 原任务当前状态
        signedPost(request, TRACE_ID)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.taskId").value(taskId))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"));
        assertEquals(1, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));
    }

    @Test
    @DisplayName("参数校验失败 → 400 + 1001（contentHash 带前缀/非法 fileType/chunkStrategy 越界/缺 traceId/负 ID）")
    void invalidParametersReturn1001() throws Exception {
        // contentHash 带 sha256: 前缀（71 字符）——契约要求裸 64 位小写 hex
        assertParamInvalid(withField("contentHash", "sha256:" + "a".repeat(64)));
        // chunkStrategy.overlap >= size
        Map<String, Object> badStrategy = validBody(910000101L);
        badStrategy.put("chunkStrategy", Map.of("size", 300, "overlap", 300));
        assertParamInvalid(badStrategy);
        // 不支持的 fileType（§17.5 白名单外）
        assertParamInvalid(withField("fileType", "EXE"));
        // 缺 traceId（POST body traceId 必填）
        Map<String, Object> missingTrace = validBody(910000103L);
        missingTrace.remove("traceId");
        assertParamInvalid(missingTrace);
        // 非正 documentId
        assertParamInvalid(withField("documentId", -1));
        // 非 http(s) sourceUrl
        assertParamInvalid(withField("sourceUrl", "ftp://example.com/a.md"));
    }

    @Test
    @DisplayName("内部签名缺失/错误 → 401 + 2010")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(post(INGEST_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(utf8("{\"documentId\":1}")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    @Test
    @DisplayName("任务不存在 → 404 + 3001；taskId 格式非法 → 400 + 1001")
    void taskQueryErrors() throws Exception {
        signedGet(INGEST_PATH + "/rag-" + "0".repeat(32), "trace-missing-task")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));

        signedGet(INGEST_PATH + "/bad.task.id", "trace-bad-task-id")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    @DisplayName("文档已 DELETED → 404 + 3001，不登记任务")
    void deletedDocumentReturns3001() throws Exception {
        long documentId = 910000201L;
        jdbcTemplate.update("""
                INSERT INTO rag_documents
                    (document_id, file_id, course_id, title, source_url, content_hash, version, status, chunk_count)
                VALUES (?, 810000201, 20001, '已删除文档', 'https://example.com/deleted.md', ?, 1, 'DELETED', 0)
                """, documentId, "b".repeat(64));
        Map<String, Object> body = validBody(documentId);
        body.put("contentHash", "c".repeat(64));

        signedPostRaw(objectMapper.writeValueAsBytes(body), TRACE_ID)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
        assertEquals(0, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void assertParamInvalid(Map<String, Object> body) throws Exception {
        byte[] json = objectMapper.writeValueAsBytes(body);
        signedPostRaw(json, TRACE_ID + "-param")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    private Map<String, Object> validBody(long documentId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("documentId", documentId);
        body.put("fileId", 810000999L);
        body.put("courseId", 20001L);
        body.put("title", "契约测试文档");
        body.put("sourceUrl", server.url("/kb/contract.md"));
        body.put("contentHash", "f".repeat(64));
        body.put("fileType", "MARKDOWN");
        body.put("traceId", TRACE_ID + "-param");
        return body;
    }

    private Map<String, Object> withField(String field, Object value) {
        Map<String, Object> body = validBody(910000100L + Math.abs(field.hashCode() % 100));
        body.put(field, value);
        return body;
    }

    private ResultActions signedPost(RagIngestRequest request, String traceId) throws Exception {
        byte[] body = objectMapper.writeValueAsBytes(request);
        return mockMvc.perform(signedBuilder(post(INGEST_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body), "POST", INGEST_PATH, body, traceId));
    }

    private ResultActions signedPostRaw(byte[] body, String traceId) throws Exception {
        return mockMvc.perform(signedBuilder(post(INGEST_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body), "POST", INGEST_PATH, body, traceId));
    }

    private ResultActions signedGet(String path, String traceId) throws Exception {
        return mockMvc.perform(signedBuilder(get(path), "GET", path, new byte[0], traceId));
    }

    private MockHttpServletRequestBuilder signedBuilder(MockHttpServletRequestBuilder builder, String method,
                                                        String path, byte[] body, String traceId) {
        return InternalSignTestSupport.signed(builder, method, path, null, body,
                signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                System.currentTimeMillis(), InternalSignTestSupport.newNonce(), traceId);
    }

    private JsonNode awaitTaskStatus(String taskId, String traceId) throws Exception {
        String path = INGEST_PATH + "/" + taskId;
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(20).toNanos();
        JsonNode data = readJson(signedGet(path, traceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value(traceId))
                .andReturn()).path("data");
        while ("PROCESSING".equals(data.path("status").asText()) && System.nanoTime() < deadline) {
            sleepQuietly(25L);
            data = readJson(signedGet(path, traceId)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andReturn()).path("data");
        }
        assertFalse("PROCESSING".equals(data.path("status").asText()),
                "任务应在 20s 内到终态: " + data);
        return data;
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
