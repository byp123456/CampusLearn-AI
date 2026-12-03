package com.campuslearn.ai.chat;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.resilience.AiResilience;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.SignedMockMvc;
import com.campuslearn.ai.support.TestEmbeddingModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T2.6 内部答疑接口契约测试（MockMvc + 真实签名过滤器/Redis nonce + 真实 PG test 库 +
 * Fake Embedding/ChatModel）：{@code POST /internal/v1/chat}（Implements.md v1.4 §11.1）。
 *
 * <p>覆盖：正常 200 data 结构（answer/citations/confidence/fallback/fallbackType/model/latencyMs/
 * sessionId/traceId 回显）、低置信兜底 200（citations=[] + faqs[]）、参数 1001、签名 2010。
 */
@AutoConfigureMockMvc
class ChatApiContractTest extends ChatTestBase {

    private static final String CHAT_PATH = "/internal/v1/chat";
    private static final long COURSE_ID = 20001L;
    private static final long DOCUMENT_ID = 950000001L;
    private static final String QUESTION = "Spring Boot 自动配置原理";
    private static final String TRACE_ID = "trace-chat-contract";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Test
    @DisplayName("正常答疑 200：data 字段齐全（citations/confidence/fallback=false/fallbackType=NONE/model/latencyMs）")
    void normalAnswerReturnsContractFields() throws Exception {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE_ID, "Spring Boot 知识库", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_ID, 0, "自动配置 chunk",
                TestEmbeddingModel.deterministicVector(QUESTION));
        chatModel.respondWith("自动配置通过条件注解生效 [950000001#0]。");

        MvcResult result = mockMvc.perform(SignedMockMvc.signedPost(signProperties, CHAT_PATH,
                        objectMapper.writeValueAsBytes(chatBody(QUESTION, COURSE_ID, List.of(COURSE_ID))), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.answer").value("自动配置通过条件注解生效 [950000001#0]。"))
                .andExpect(jsonPath("$.data.citations.length()").value(1))
                .andExpect(jsonPath("$.data.citations[0].documentId").value(DOCUMENT_ID))
                .andExpect(jsonPath("$.data.citations[0].courseId").value(COURSE_ID))
                .andExpect(jsonPath("$.data.citations[0].title").value("Spring Boot 知识库"))
                .andExpect(jsonPath("$.data.citations[0].similarity").value(1.0))
                .andExpect(jsonPath("$.data.citations[0].snippet").isString())
                .andExpect(jsonPath("$.data.confidence").value(1.0))
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.fallbackType").value("NONE"))
                .andExpect(jsonPath("$.data.model").value("test-chat-model"))
                .andExpect(jsonPath("$.data.latencyMs").isNumber())
                .andExpect(jsonPath("$.data.sessionId").value("session-contract"))
                // T2.8：正常路径可空字段 circuitState 为 null（仅熔断降级填 OPEN）
                .andExpect(jsonPath("$.data.circuitState").value(nullValue()))
                .andReturn();

        String rawBody = result.getResponse().getContentAsString();
        assertTrue(rawBody.matches("(?s).*\"confidence\":1\\.00.*"),
                "confidence 必须 round(top1,2) 且保留 2 位小数，raw=" + rawBody);
        assertTrue(rawBody.matches("(?s).*\"similarity\":1\\.0000.*"),
                "citation similarity 必须保留 4 位小数，raw=" + rawBody);
        JsonNode data = objectMapper.readTree(rawBody).path("data");
        assertFalse(data.path("fallback").asBoolean());
        assertTrue(data.path("latencyMs").asLong() >= 0);
    }

    @Test
    @DisplayName("低置信兜底 200：fallback=true、fallbackType=FAQ、citations=[]、faqs[]")
    void lowConfidenceFallbackStructure() throws Exception {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE_ID, "无关文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_ID, 0, "无关内容",
                TestEmbeddingModel.deterministicVector("完全不相关主题"));
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE_ID, "兜底 FAQ 问题", "兜底 FAQ 回答", true);

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, CHAT_PATH,
                        objectMapper.writeValueAsBytes(chatBody("无人机配送算法", COURSE_ID, List.of(COURSE_ID))),
                        TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.fallbackType").value("FAQ"))
                .andExpect(jsonPath("$.data.citations").isArray())
                .andExpect(jsonPath("$.data.citations.length()").value(0))
                .andExpect(jsonPath("$.data.faqs.length()").value(1))
                .andExpect(jsonPath("$.data.faqs[0].question").value("兜底 FAQ 问题"))
                .andExpect(jsonPath("$.data.faqs[0].answer").value("兜底 FAQ 回答"))
                .andExpect(jsonPath("$.data.circuitState").value(nullValue()));
    }

    @Test
    @DisplayName("熔断降级 200：circuitState=OPEN、fallback=true、fallbackType=FAQ、citations=[]（契约 §6.1）")
    void circuitOpenFallbackReturnsOpenState() throws Exception {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE_ID, "Spring Boot 知识库", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE_ID, 0, "自动配置 chunk",
                TestEmbeddingModel.deterministicVector(QUESTION));
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE_ID, "熔断 FAQ 问题", "熔断 FAQ 回答", true);
        circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER).transitionToOpenState();

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, CHAT_PATH,
                        objectMapper.writeValueAsBytes(chatBody(QUESTION, COURSE_ID, List.of(COURSE_ID))),
                        TRACE_ID + "-open"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.fallbackType").value("FAQ"))
                .andExpect(jsonPath("$.data.circuitState").value("OPEN"))
                .andExpect(jsonPath("$.data.citations.length()").value(0))
                .andExpect(jsonPath("$.data.faqs.length()").value(1));
    }

    @Test
    @DisplayName("参数校验失败 → 400 + 1001（traceId/question/accessibleCourseIds/courseId 归属/userId）")
    void invalidParametersReturn1001() throws Exception {
        assertParamInvalid(withoutField("traceId"));
        assertParamInvalid(withField("question", ""));
        assertParamInvalid(withField("question", "a".repeat(1001)));
        assertParamInvalid(withField("accessibleCourseIds", List.of()));
        assertParamInvalid(withoutField("accessibleCourseIds"));
        assertParamInvalid(withField("courseId", 20002L));
        assertParamInvalid(withoutField("userId"));
        assertParamInvalid(withField("userId", 0));
        assertParamInvalid(withField("traceId", ""));
    }

    @Test
    @DisplayName("内部签名缺失 → 401 + 2010")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(post(CHAT_PATH)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                chatBody(QUESTION, COURSE_ID, List.of(COURSE_ID)))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private Map<String, Object> chatBody(String question, Long courseId, List<Long> accessibleCourseIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("traceId", TRACE_ID);
        body.put("userId", 10001L);
        body.put("question", question);
        if (courseId != null) {
            body.put("courseId", courseId);
        }
        body.put("accessibleCourseIds", accessibleCourseIds);
        body.put("sessionId", "session-contract");
        return body;
    }

    private Map<String, Object> withField(String field, Object value) {
        Map<String, Object> body = chatBody(QUESTION, COURSE_ID, List.of(COURSE_ID));
        body.put(field, value);
        return body;
    }

    private Map<String, Object> withoutField(String field) {
        Map<String, Object> body = chatBody(QUESTION, COURSE_ID, List.of(COURSE_ID));
        body.remove(field);
        return body;
    }

    private void assertParamInvalid(Map<String, Object> body) throws Exception {
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, CHAT_PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID + "-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
