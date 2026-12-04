package com.campuslearn.ai.recommend;

import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ai-service 推荐重排“慢而成功”熔断开闸测试（G5 MAJ-02 修复）。
 *
 * <p>用独立 CB（慢调用阈值 100ms、窗口 4、minCalls 2）证明：
 * <b>慢但成功的调用也会被计为慢调用，达到占比阈值后 OPEN，OPEN 后不再调用模型</b>；
 * 低于阈值则保持 CLOSED（阈值语义有效）。生产配置 4000ms/50%（G5 r2 NEW-MAJ-01 校准：
 * 高于实测真实重排 1852–2248ms，正常 ~2s rerank 不再被误判为慢调用）由
 * {@link RecommendRerankApiContractTest#rerankCircuitBreakerSlowCallConfig} 断言。
 */
class RecommendResilienceSlowCallTest {

    private static final String TRACE_ID = "trace-rerank-slow";
    private static final int SLOW_CALL_MS = 100;

    private ChatModel chatModel;
    private CircuitBreakerRegistry registry;
    private RecommendRerankService service;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50.0f)
                .slowCallRateThreshold(50.0f)
                .slowCallDurationThreshold(Duration.ofMillis(SLOW_CALL_MS))
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .build();
        registry = CircuitBreakerRegistry.ofDefaults();
        registry.circuitBreaker(RecommendResilience.RERANK_CIRCUIT_BREAKER, config);
        AiProperties aiProperties = new AiProperties();
        aiProperties.getModel().setChat("test-chat-model");
        RecommendProperties properties = new RecommendProperties();
        service = new RecommendRerankService(
                chatModel,
                new RecommendPromptBuilder(aiProperties, properties),
                new RecommendRerankParser(new ObjectMapper()),
                new RecommendResilience(registry),
                properties);
    }

    @Test
    @DisplayName("慢而成功：2 次慢调用后 CB OPEN，open 期间快速兜底且不再调用模型")
    void slowSuccessfulCallsOpenCircuit() {
        assertThat(circuitBreaker().getCircuitBreakerConfig().getSlowCallDurationThreshold())
                .isEqualTo(Duration.ofMillis(SLOW_CALL_MS));
        assertThat(circuitBreaker().getCircuitBreakerConfig().getMinimumNumberOfCalls()).isEqualTo(2);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Thread.sleep(SLOW_CALL_MS + 50L);
            return response("{\"ranking\":[20002,20001],\"explanation\":\"慢但合法的解释\"}");
        });

        RecommendRerankResponse first = service.rerank(request());
        assertThat(first.fallback()).isFalse();
        // 第一次 150ms 慢调用已计入“慢而成功”（阈值 100ms）
        assertThat(circuitBreaker().getMetrics().getNumberOfSlowSuccessfulCalls())
                .isGreaterThanOrEqualTo(1);
        assertThat(circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        RecommendRerankResponse second = service.rerank(request());
        assertThat(second.fallback()).isFalse();
        assertThat(circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);

        RecommendRerankResponse openFallback = service.rerank(request());
        assertThat(openFallback.fallback()).isTrue();
        assertThat(openFallback.explanation()).isNull();
        assertThat(openFallback.ranking()).containsExactly(20001L, 20002L);
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    @DisplayName("低于慢调用阈值：保持 CLOSED，不计慢调用（阈值语义有效）")
    void fastSuccessfulCallsKeepCircuitClosed() {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Thread.sleep(10L);
            return response("{\"ranking\":[20002,20001],\"explanation\":\"快而合法\"}");
        });

        service.rerank(request());
        service.rerank(request());

        assertThat(circuitBreaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(circuitBreaker().getMetrics().getNumberOfSlowSuccessfulCalls()).isZero();
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    // ------------------------------------------------------------------ helpers

    private CircuitBreaker circuitBreaker() {
        return registry.circuitBreaker(RecommendResilience.RERANK_CIRCUIT_BREAKER);
    }

    private static RecommendRerankRequest request() {
        return new RecommendRerankRequest(TRACE_ID, 10001L, "HOME", List.of(
                new RecommendRerankRequest.Candidate(20001L, "Java 后端实战",
                        new BigDecimal("0.76"), "与你关注的标签「java」匹配"),
                new RecommendRerankRequest.Candidate(20002L, "MySQL 性能优化",
                        new BigDecimal("0.60"), "热门课程")));
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
