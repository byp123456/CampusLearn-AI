package com.campuslearn.ai.chat;

import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.resilience.AiResilience;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.8 韧性降级演练集成测试（真实 PG test 库 + 真实 Redis db1 + Fake ChatModel/EmbeddingModel，
 * 禁止外网/H2；关闭低置信缓存以聚焦熔断演练）。
 *
 * <p>覆盖 AC-M2-05：
 * <ul>
 *   <li>Fake ChatModel 连续失败 ≥ minimumNumberOfCalls(10) → {@code dashscope-chat} OPEN；
 *       后续调用短路（模型调用次数不再增加）→ HTTP 200 兜底 + {@code circuitState=OPEN}；</li>
 *   <li>reset/半开（3 次成功）后恢复可正常回答；</li>
 *   <li>embedding 连续失败 ≥10 → {@code dashscope-embedding} OPEN → 200 兜底 {@code circuitState=OPEN}；</li>
 *   <li>正常路径 {@code circuitState=null}；{@code ai_chat_fallback_total}/{@code ai_chat_latency_seconds}
 *       与 Resilience4j 自带 {@code resilience4j.circuitbreaker.state} 指标可断言。</li>
 * </ul>
 */
@TestPropertySource(properties = "app.ai.lowconf-cache-enabled=false")
class ChatResilienceIntegrationTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final long DOCUMENT_ID = 990000001L;
    private static final String QUESTION = "Spring Boot 自动配置原理";
    private static final String TRACE_ID = "trace-resilience";
    private static final String CB_STATE_METRIC = "resilience4j.circuitbreaker.state";

    @Autowired
    private ChatService chatService;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;
    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @DisplayName("chat 连续 10 次失败 → CB OPEN → 后续短路不调模型 → 200 兜底 circuitState=OPEN；reset 后恢复")
    void chatCircuitBreakerOpensThenShortCircuitsAndRecovers() {
        insertAnswerableContext();
        chatModel.failWith(new IllegalStateException("simulated dashscope timeout"));

        ChatAnswerResponse last = null;
        for (int i = 1; i <= 10; i++) {
            last = chatService.chat(request("chat-" + i));
            assertTrue(last.fallback(), "第 " + i + " 次调用应 200 兜底");
            assertEquals(FallbackType.FAQ, last.fallbackType(), "第 " + i + " 次兜底 FAQ");
            assertEquals(0, last.citations().size());
            if (i < 10) {
                assertNull(last.circuitState(), "第 " + i + " 次熔断仍未打开 → circuitState=null");
                assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState());
            }
        }

        assertEquals(CircuitBreaker.State.OPEN, aiResilience.chatState(),
                "连续失败 ≥ minimumNumberOfCalls(10) 必须熔断 OPEN");
        assertEquals("OPEN", last.circuitState(), "触发熔断的本次兜底响应必须带 circuitState=OPEN");
        assertEquals(10, chatModel.callCount());

        ChatAnswerResponse shortCircuited = chatService.chat(request("chat-11"));
        assertTrue(shortCircuited.fallback());
        assertEquals(FallbackType.FAQ, shortCircuited.fallbackType());
        assertEquals("OPEN", shortCircuited.circuitState());
        assertEquals(10, chatModel.callCount(), "熔断 OPEN 后短路，不得再调用模型");
        assertTrue(shortCircuited.citations().isEmpty());

        Gauge openGauge = meterRegistry.find(CB_STATE_METRIC)
                .tag("name", AiResilience.CHAT_CIRCUIT_BREAKER)
                // Resilience4j 非 legacy 指标的 state 标签为小写枚举（open/closed/half_open）
                .tag("state", "open")
                .gauge();
        assertNotNull(openGauge, "必须保留 Resilience4j 自带 resilience4j.circuitbreaker.state 指标；实际 gauges="
                + circuitBreakerStateGauges());
        assertEquals(1.0d, openGauge.value(), 1e-9);

        aiResilience.reset();
        chatModel.respondWith("自动配置通过条件注解生效 " + marker() + "。");
        ChatAnswerResponse recovered = chatService.chat(request("chat-12"));
        assertFalse(recovered.fallback(), "reset 后恢复可正常回答");
        assertNull(recovered.circuitState());
        assertEquals(11, chatModel.callCount());
        assertTrue(recovered.citations().size() == 1);
    }

    @Test
    @DisplayName("embedding 连续 10 次失败 → CB OPEN → 兜底 circuitState=OPEN、不再调 embedding；reset 后恢复")
    void embeddingCircuitBreakerOpensAndFallsBack() {
        insertAnswerableContext();
        embeddingModel.failAlways(true);

        ChatAnswerResponse last = null;
        for (int i = 1; i <= 10; i++) {
            last = chatService.chat(request("embed-" + i));
            assertTrue(last.fallback(), "第 " + i + " 次检索失败应 200 兜底");
            assertEquals(FallbackType.FAQ, last.fallbackType());
            assertEquals(0, chatModel.callCount(), "检索失败不得调用模型");
            if (i < 10) {
                assertNull(last.circuitState(), "第 " + i + " 次 embedding 熔断未开 → circuitState=null");
                assertEquals(CircuitBreaker.State.CLOSED, aiResilience.embeddingState());
            }
        }

        assertEquals(CircuitBreaker.State.OPEN, aiResilience.embeddingState(),
                "embedding 连续失败 ≥10 必须熔断 OPEN");
        assertEquals("OPEN", last.circuitState());
        assertEquals(10, embeddingModel.callCount());

        ChatAnswerResponse shortCircuited = chatService.chat(request("embed-11"));
        assertTrue(shortCircuited.fallback());
        assertEquals("OPEN", shortCircuited.circuitState());
        assertEquals(10, embeddingModel.callCount(), "embedding 熔断后短路，不得再调用 embedding");

        aiResilience.reset();
        embeddingModel.failAlways(false);
        chatModel.respondWith("自动配置通过条件注解生效 " + marker() + "。");
        ChatAnswerResponse recovered = chatService.chat(request("embed-12"));
        assertFalse(recovered.fallback(), "reset 后 embedding/答疑恢复");
        assertNull(recovered.circuitState());
    }

    @Test
    @DisplayName("正常路径 circuitState=null；fallback/latency 指标打点；resilience4j CB 状态指标存在")
    void normalPathHasNullCircuitStateAndMetricsAreRecorded() {
        insertAnswerableContext();
        chatModel.respondWith("自动配置通过条件注解生效 " + marker() + "。");

        double faqFallbacksBefore = fallbackCount(FallbackType.FAQ);
        long timerCountBefore = latencyTimerCount();

        ChatAnswerResponse normal = chatService.chat(request("normal"));
        assertFalse(normal.fallback());
        assertNull(normal.circuitState(), "正常路径不得填 circuitState");
        assertEquals(faqFallbacksBefore, fallbackCount(FallbackType.FAQ), 1e-9,
                "正常路径不得增加 fallback 计数");
        assertEquals(timerCountBefore + 1, latencyTimerCount(), "每次答疑必须记录 ai_chat_latency_seconds");

        ChatAnswerResponse fallback = chatService.chat(new ChatRequest(
                TRACE_ID + "-low-confidence", 10001L, "完全无关的低置信问题", COURSE,
                List.of(COURSE), null, null));
        assertTrue(fallback.fallback());
        assertEquals(FallbackType.FAQ, fallback.fallbackType());
        assertNull(fallback.circuitState(), "普通低置信兜底（非熔断）circuitState=null");
        assertEquals(faqFallbacksBefore + 1, fallbackCount(FallbackType.FAQ), 1e-9,
                "兜底必须增加 ai_chat_fallback_total{fallback_type=FAQ}");
        assertEquals(timerCountBefore + 2, latencyTimerCount());

        assertFalse(meterRegistry.find(CB_STATE_METRIC).gauges().isEmpty(),
                "Resilience4j 自带熔断状态指标必须保留；实际 metrics=" + resilienceMetricNames());
        assertTrue(meterRegistry.find(CB_STATE_METRIC).gauges().stream()
                        .anyMatch(gauge -> AiResilience.CHAT_CIRCUIT_BREAKER
                                .equals(gauge.getId().getTag("name"))),
                "熔断状态指标应包含 dashscope-chat");
        assertTrue(meterRegistry.find(CB_STATE_METRIC).gauges().stream()
                        .anyMatch(gauge -> AiResilience.EMBEDDING_CIRCUIT_BREAKER
                                .equals(gauge.getId().getTag("name"))),
                "熔断状态指标应包含 dashscope-embedding");
    }

    @Test
    @DisplayName("半开恢复：OPEN → HALF_OPEN 后 3 次成功调用 → CLOSED（permittedNumberOfCallsInHalfOpenState=3）")
    void halfOpenRecoversAfterPermittedSuccessfulCalls() {
        insertAnswerableContext();
        chatModel.respondWith("自动配置通过条件注解生效 " + marker() + "。");
        CircuitBreaker chatBreaker = circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER);

        chatBreaker.transitionToOpenState();
        assertEquals(CircuitBreaker.State.OPEN, aiResilience.chatState());
        assertEquals("OPEN", aiResilience.chatStateName());

        chatBreaker.transitionToHalfOpenState();
        assertEquals("HALF_OPEN", aiResilience.chatStateName());

        assertFalse(chatService.chat(request("half-1")).fallback());
        assertEquals(CircuitBreaker.State.HALF_OPEN, aiResilience.chatState(),
                "半开状态下首个成功调用后仍为 HALF_OPEN");
        assertFalse(chatService.chat(request("half-2")).fallback());
        assertEquals(CircuitBreaker.State.HALF_OPEN, aiResilience.chatState());
        assertFalse(chatService.chat(request("half-3")).fallback());
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState(),
                "半开允许 3 次成功调用后必须恢复 CLOSED");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void insertAnswerableContext() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "Spring Boot 文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "自动配置命中内容",
                TestEmbeddingModel.deterministicVector(QUESTION));
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "熔断兜底 FAQ", "熔断兜底回答", true);
    }

    private String marker() {
        return "[" + DOCUMENT_ID + "#0]";
    }

    private ChatRequest request(String suffix) {
        return new ChatRequest(TRACE_ID + "-" + suffix, 10001L, QUESTION, COURSE,
                List.of(COURSE), null, null);
    }

    private double fallbackCount(FallbackType type) {
        Counter counter = meterRegistry.find(AiChatMetrics.FALLBACK_COUNTER)
                .tag(AiChatMetrics.FALLBACK_TYPE_TAG, type.name()).counter();
        return counter == null ? 0.0d : counter.count();
    }

    private long latencyTimerCount() {
        Timer timer = meterRegistry.find(AiChatMetrics.LATENCY_TIMER).timer();
        return timer == null ? 0L : timer.count();
    }

    private java.util.List<String> resilienceMetricNames() {
        return meterRegistry.getMeters().stream()
                .map(meter -> meter.getId().getName())
                .distinct()
                .filter(name -> name.contains("resilience4j") || name.startsWith("ai_"))
                .toList();
    }

    private java.util.List<String> circuitBreakerStateGauges() {
        return meterRegistry.find(CB_STATE_METRIC).gauges().stream()
                .map(gauge -> gauge.getId().toString())
                .toList();
    }
}
