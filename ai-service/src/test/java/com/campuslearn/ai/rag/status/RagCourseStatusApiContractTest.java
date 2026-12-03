package com.campuslearn.ai.rag.status;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.rag.search.RagSearchService;
import com.campuslearn.ai.rag.search.api.dto.RagSearchRequest;
import com.campuslearn.ai.rag.search.api.dto.RagSearchResponse;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.RagTestBase;
import com.campuslearn.ai.support.SignedMockMvc;
import com.campuslearn.ai.support.TestEmbeddingModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T2.11 内部课程上下架同步接口契约/集成测试（MockMvc + 真实内部签名过滤器/Redis nonce + 真实 PG test 库）：
 * {@code POST /internal/v1/rag/course-status}（Implements.md v1.4 §11.7.2）。
 *
 * <p>覆盖：下架后默认 onShelfOnly=true 检索不返回、onShelfOnly=false 仍可检索；重新上架恢复；
 * 重复调用幂等（upsert）、乱序 LWW；参数 1001；签名缺失 2010。
 */
@AutoConfigureMockMvc
class RagCourseStatusApiContractTest extends RagTestBase {

    private static final String PATH = "/internal/v1/rag/course-status";
    private static final long COURSE_ID = 20001L;
    private static final String QUESTION = "Redis 缓存穿透";
    private static final String TRACE_ID = "trace-course-status";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private RagSearchService ragSearchService;
    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void seedSearchableDocument() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, 960000001L, COURSE_ID, "Redis 缓存知识库", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_ID, 0, "缓存穿透 chunk",
                TestEmbeddingModel.deterministicVector(QUESTION));
    }

    @Test
    @DisplayName("下架 → 默认检索（onShelfOnly=true）不返回；onShelfOnly=false 仍返回；重新上架恢复")
    void offShelfFiltersSearchAndOnShelfRestores() throws Exception {
        assertEquals(1, search(true).size(), "初始默认上架应可检索");

        sync(false, TRACE_ID)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.courseId").value(COURSE_ID))
                .andExpect(jsonPath("$.data.onShelf").value(false));

        assertFalse(jdbcTemplate.queryForObject(
                "SELECT on_shelf FROM rag_course_status WHERE course_id = ?", Boolean.class, COURSE_ID));
        assertTrue(search(true).isEmpty(), "下架课程 chunk 不得被默认检索命中（§17.4 T+5min SLO）");
        assertEquals(1, search(false).size(), "onShelfOnly=false 时调试检索仍可见（契约 §11.6）");

        sync(true, TRACE_ID + "-reshelf").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onShelf").value(true));
        assertEquals(1, search(true).size(), "重新上架后检索恢复");
    }

    @Test
    @DisplayName("幂等 upsert：重复同状态调用只有一行；乱序调用以最后一次为准（LWW）")
    void repeatedAndOutOfOrderSyncIsIdempotentLww() throws Exception {
        sync(false, TRACE_ID + "-1").andExpect(status().isOk());
        sync(false, TRACE_ID + "-2").andExpect(status().isOk());
        assertEquals(1, countRows("SELECT COUNT(*) FROM rag_course_status WHERE course_id = ?", COURSE_ID),
                "同 course_id 幂等 upsert 只保留一行");

        // LWW：false → true → false，最终生效 false
        sync(true, TRACE_ID + "-3").andExpect(status().isOk());
        sync(false, TRACE_ID + "-4").andExpect(status().isOk());
        assertFalse(jdbcTemplate.queryForObject(
                "SELECT on_shelf FROM rag_course_status WHERE course_id = ?", Boolean.class, COURSE_ID));
        assertTrue(search(true).isEmpty());
    }

    @Test
    @DisplayName("参数校验失败 → 400 + 1001（courseId/onShelf/traceId 缺失或非法）")
    void invalidParametersReturn1001() throws Exception {
        assertParamInvalid(withField("courseId", null));
        assertParamInvalid(withField("courseId", 0));
        assertParamInvalid(withField("courseId", -1));
        assertParamInvalid(withField("onShelf", null));
        assertParamInvalid(withField("traceId", null));
        assertParamInvalid(withField("traceId", "x".repeat(65)));
    }

    @Test
    @DisplayName("内部签名缺失 → 401 + 2010")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(validBody(false))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------ helpers

    private org.springframework.test.web.servlet.ResultActions sync(boolean onShelf, String traceId)
            throws Exception {
        return mockMvc.perform(SignedMockMvc.signedPost(signProperties, PATH,
                objectMapper.writeValueAsBytes(validBody(onShelf)), traceId));
    }

    private List<?> search(boolean onShelfOnly) {
        RagSearchResponse response = ragSearchService.search(new RagSearchRequest(
                COURSE_ID, QUESTION, 5, 40, onShelfOnly, TRACE_ID + "-search"));
        return response.chunks();
    }

    private Map<String, Object> validBody(boolean onShelf) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("courseId", COURSE_ID);
        body.put("onShelf", onShelf);
        body.put("traceId", TRACE_ID);
        return body;
    }

    private Map<String, Object> withField(String field, Object value) {
        Map<String, Object> body = validBody(false);
        if (value == null) {
            body.remove(field);
        } else {
            body.put(field, value);
        }
        return body;
    }

    private void assertParamInvalid(Map<String, Object> body) throws Exception {
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID + "-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
