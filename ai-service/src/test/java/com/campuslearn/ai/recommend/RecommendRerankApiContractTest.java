package com.campuslearn.ai.recommend;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import com.campuslearn.ai.support.FakeChatTestConfig;
import com.campuslearn.ai.support.SignedMockMvc;
import com.campuslearn.ai.support.TestChatModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 内部推荐重排接口契约测试（M3 T3.6 / {@code Implements.md} v1.5 §11.2 / AC-M3-04）。
 *
 * <p>MockMvc + 真实内部签名过滤器/Redis nonce + Fake ChatModel（禁止外网、禁止真实 DashScope）：
 * <ul>
 *   <li>正常：200 + ranking/explanation/fallback=false，traceId 回显；</li>
 *   <li>非法 JSON / 非候选 id / 空输出 / 模型异常 / 熔断打开 → 200 + 原候选顺序 + fallback=true；</li>
 *   <li>参数错误 → 400/1001；未签名 → 401/2010。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FakeChatTestConfig.class)
class RecommendRerankApiContractTest {

    private static final String RERANK_PATH = "/internal/v1/recommend/rerank";
    private static final String TRACE_ID = "trace-rerank-contract";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TestChatModel chatModel;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void setUp() {
        chatModel.reset();
        circuitBreakerRegistry.circuitBreaker(RecommendResilience.RERANK_CIRCUIT_BREAKER).reset();
    }

    @AfterEach
    void tearDown() {
        chatModel.reset();
        circuitBreakerRegistry.circuitBreaker(RecommendResilience.RERANK_CIRCUIT_BREAKER).reset();
    }

    @Test
    @DisplayName("正常：200 + data.ranking/explanation/fallback=false + traceId 回显")
    void validRerankReturnsRankingAndExplanation() throws Exception {
        chatModel.respondWith("{\"ranking\":[20002,20001],\"explanation\":\"按标签匹配优先\"}");

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, RERANK_PATH,
                        objectMapper.writeValueAsBytes(requestBody("HOME")), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.ranking[0]").value(20002))
                .andExpect(jsonPath("$.data.ranking[1]").value(20001))
                .andExpect(jsonPath("$.data.explanation").value("按标签匹配优先"))
                .andExpect(jsonPath("$.data.fallback").value(false));

        assertThat(chatModel.callCount()).isEqualTo(1);
        assertThat(chatModel.lastSystemText()).contains("只能重排").contains("JSON");
    }

    @Test
    @DisplayName("非法 JSON 输出：200 + 原候选顺序 + explanation=null + fallback=true")
    void invalidJsonOutputFallsBack() throws Exception {
        chatModel.respondWith("模型返回了一段普通文本，不是 JSON");

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, RERANK_PATH,
                        objectMapper.writeValueAsBytes(requestBody("HOME")), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.ranking[0]").value(20001))
                .andExpect(jsonPath("$.data.ranking[1]").value(20002))
                .andExpect(jsonPath("$.data.explanation").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.fallback").value(true));
    }

    @Test
    @DisplayName("ranking 含候选外 courseId：200 兜底（不抛 5xx）")
    void unknownCourseIdFallsBack() throws Exception {
        chatModel.respondWith("{\"ranking\":[99999,20001],\"explanation\":\"非法\"}");

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, RERANK_PATH,
                        objectMapper.writeValueAsBytes(requestBody("HOME")), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.ranking[0]").value(20001))
                .andExpect(jsonPath("$.data.ranking[1]").value(20002));
    }

    @Test
    @DisplayName("模型异常：200 兜底（原候选顺序 + fallback=true），不抛 5xx")
    void modelFailureFallsBack() throws Exception {
        chatModel.failWith(new IllegalStateException("dashscope timeout"));

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, RERANK_PATH,
                        objectMapper.writeValueAsBytes(requestBody("HOME")), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.ranking[0]").value(20001));
    }

    @Test
    @DisplayName("熔断打开：快速 200 兜底，不调用 ChatModel")
    void circuitOpenFallsBackWithoutModelCall() throws Exception {
        circuitBreakerRegistry.circuitBreaker(RecommendResilience.RERANK_CIRCUIT_BREAKER)
                .transitionToOpenState();
        chatModel.respondWith("{\"ranking\":[20002,20001],\"explanation\":\"不应调用\"}");

        mockMvc.perform(SignedMockMvc.signedPost(signProperties, RERANK_PATH,
                        objectMapper.writeValueAsBytes(requestBody("HOME")), TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.ranking[0]").value(20001));

        assertThat(chatModel.callCount()).isZero();
    }

    @Test
    @DisplayName("参数校验：空候选 / userId=0 / scene 非法 → 400/1001")
    void invalidParametersReturn1001() throws Exception {
        assertParamInvalid(withoutField("candidates"));
        assertParamInvalid(withField("candidates", List.of()));
        assertParamInvalid(withField("userId", 0));
        assertParamInvalid(withoutField("scene"));
        assertParamInvalid(withField("scene", "UNKNOWN"));
        assertParamInvalid(withField("traceId", ""));
        assertParamInvalid(withField("traceId", "x".repeat(65)));
    }

    @Test
    @DisplayName("G5 MAJ-02 配置：dashscope-rerank 独立熔断慢调用阈值 4000ms/占比 50%（高于真实重排 P95，可开闸）")
    void rerankCircuitBreakerSlowCallConfig() {
        var rerankConfig = circuitBreakerRegistry
                .circuitBreaker(RecommendResilience.RERANK_CIRCUIT_BREAKER)
                .getCircuitBreakerConfig();
        // G5 r2 NEW-MAJ-01 校准：真实重排实测 1852–2248ms，阈值必须高于真实延迟；旧值 1200ms 下
        // 正常“慢而成功”在 10 次 minCalls 后慢调用率 100% → CB 稳态 OPEN、解释缓存长期冷。
        // 4000ms 保证真实 rerank（~2s）不再被计为慢调用，同时仍远低于答疑 15s。
        assertThat(rerankConfig.getSlowCallDurationThreshold())
                .isGreaterThan(java.time.Duration.ofMillis(2_248))
                .isEqualTo(java.time.Duration.ofMillis(4_000));
        assertThat(rerankConfig.getSlowCallRateThreshold()).isEqualTo(50.0f);
        assertThat(rerankConfig.getFailureRateThreshold()).isEqualTo(50.0f);

        // 与答疑实例隔离：dashscope-chat 仍沿用 default 的 15s 慢调用阈值（答疑真实 P95≈10.2s）
        var chatConfig = circuitBreakerRegistry
                .circuitBreaker("dashscope-chat")
                .getCircuitBreakerConfig();
        assertThat(chatConfig.getSlowCallDurationThreshold())
                .isEqualTo(java.time.Duration.ofSeconds(15));
    }

    @Test
    @DisplayName("未签名请求 → 401/2010")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(post(RERANK_PATH)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(requestBody("HOME"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------ helpers

    private java.util.Map<String, Object> requestBody(String scene) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("traceId", TRACE_ID);
        body.put("userId", 10001L);
        body.put("scene", scene);
        body.put("candidates", List.of(
                candidate(20001L, "Java 后端实战", "0.76", "与你关注的标签「java」匹配"),
                candidate(20002L, "MySQL 性能优化", "0.60", "热门课程")));
        return body;
    }

    private static java.util.Map<String, Object> candidate(long courseId, String title, String score,
                                                           String ruleReason) {
        java.util.Map<String, Object> candidate = new java.util.LinkedHashMap<>();
        candidate.put("courseId", courseId);
        candidate.put("title", title);
        candidate.put("score", new BigDecimal(score));
        candidate.put("ruleReason", ruleReason);
        return candidate;
    }

    private java.util.Map<String, Object> withField(String field, Object value) {
        java.util.Map<String, Object> body = requestBody("HOME");
        body.put(field, value);
        return body;
    }

    private java.util.Map<String, Object> withoutField(String field) {
        java.util.Map<String, Object> body = requestBody("HOME");
        body.remove(field);
        return body;
    }

    private void assertParamInvalid(java.util.Map<String, Object> body) throws Exception {
        mockMvc.perform(SignedMockMvc.signedPost(signProperties, RERANK_PATH,
                        objectMapper.writeValueAsBytes(body), TRACE_ID + "-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
