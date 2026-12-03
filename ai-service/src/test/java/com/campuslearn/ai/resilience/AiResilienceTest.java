package com.campuslearn.ai.resilience;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.8 {@link AiResilience} 单测：两个独立熔断器（dashscope-chat / dashscope-embedding）、
 * 失败率开门、开门短路（不再调用底层）、embedding 与 chat 互不影响、reset 恢复、状态名（CLOSED/OPEN/HALF_OPEN）。
 *
 * <p>真实 yml 配置锁定（50%/20/10/30s/3/5s/50%）由
 * {@link com.campuslearn.ai.AiServiceApplicationTests} 在 Spring 上下文中断言。
 */
class AiResilienceTest {

    private CircuitBreakerRegistry registry;
    private AiResilience aiResilience;

    @BeforeEach
    void setUp() {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .failureRateThreshold(50.0f)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build();
        registry = CircuitBreakerRegistry.of(config);
        aiResilience = new AiResilience(registry);
    }

    @Test
    @DisplayName("实例名固定：dashscope-chat / dashscope-embedding，初始 CLOSED")
    void breakerNamesAndInitialState() {
        assertEquals("dashscope-chat", AiResilience.CHAT_CIRCUIT_BREAKER);
        assertEquals("dashscope-embedding", AiResilience.EMBEDDING_CIRCUIT_BREAKER);
        assertTrue(registry.find(AiResilience.CHAT_CIRCUIT_BREAKER).isPresent());
        assertTrue(registry.find(AiResilience.EMBEDDING_CIRCUIT_BREAKER).isPresent());
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState());
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.embeddingState());
        assertEquals("CLOSED", aiResilience.chatStateName());
        assertEquals("CLOSED", aiResilience.embeddingStateName());
    }

    @Test
    @DisplayName("executeChat/executeEmbedding：正常时透传结果")
    void executesSupplierAndReturnsResult() {
        assertEquals("answer", aiResilience.executeChat(() -> "answer"));
        assertEquals("vector", aiResilience.executeEmbedding(() -> "vector"));
    }

    @Test
    @DisplayName("chat 连续失败 ≥ minimumNumberOfCalls → OPEN；后续短路且不再执行 supplier")
    void chatFailuresOpenCircuitAndShortCircuit() {
        AtomicInteger supplierCalls = new AtomicInteger();
        RuntimeException failure = new IllegalStateException("dashscope timeout");

        for (int i = 0; i < 3; i++) {
            assertThrows(IllegalStateException.class, () -> aiResilience.executeChat(() -> {
                supplierCalls.incrementAndGet();
                throw failure;
            }));
        }

        assertEquals(CircuitBreaker.State.OPEN, aiResilience.chatState());
        assertEquals("OPEN", aiResilience.chatStateName());
        assertEquals(3, supplierCalls.get());

        assertThrows(CallNotPermittedException.class, () -> aiResilience.executeChat(() -> {
            supplierCalls.incrementAndGet();
            return "never";
        }));
        assertEquals(3, supplierCalls.get(), "熔断 OPEN 后不得再调用底层（短路）");
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.embeddingState(), "chat 熔断不影响 embedding");
    }

    @Test
    @DisplayName("embedding 连续失败 → embedding OPEN，chat 保持 CLOSED（互不影响）")
    void embeddingFailuresOpenEmbeddingCircuitOnly() {
        RuntimeException failure = new IllegalStateException("embedding timeout");
        for (int i = 0; i < 3; i++) {
            assertThrows(IllegalStateException.class, () -> aiResilience.executeEmbedding(() -> {
                throw failure;
            }));
        }

        assertEquals(CircuitBreaker.State.OPEN, aiResilience.embeddingState());
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState());
        assertEquals("answer", aiResilience.executeChat(() -> "answer"));
    }

    @Test
    @DisplayName("reset：两个熔断器恢复 CLOSED 并可继续执行（降级演练恢复路径）")
    void resetClosesBothCircuits() {
        for (int i = 0; i < 3; i++) {
            assertThrows(IllegalStateException.class, () -> aiResilience.executeChat(() -> {
                throw new IllegalStateException("fail");
            }));
            assertThrows(IllegalStateException.class, () -> aiResilience.executeEmbedding(() -> {
                throw new IllegalStateException("fail");
            }));
        }
        assertEquals(CircuitBreaker.State.OPEN, aiResilience.chatState());
        assertEquals(CircuitBreaker.State.OPEN, aiResilience.embeddingState());

        aiResilience.reset();

        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState());
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.embeddingState());
        assertEquals("recovered", aiResilience.executeChat(() -> "recovered"));
    }

    @Test
    @DisplayName("状态名：OPEN/HALF_OPEN/CLOSED 与 CircuitBreaker.State 对齐")
    void stateNamesFollowCircuitBreakerStates() {
        CircuitBreaker chat = registry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER);
        chat.transitionToOpenState();
        assertEquals(CircuitBreaker.State.OPEN, aiResilience.chatState());
        assertEquals("OPEN", aiResilience.chatStateName());

        chat.transitionToHalfOpenState();
        assertEquals(CircuitBreaker.State.HALF_OPEN, aiResilience.chatState());
        assertEquals("HALF_OPEN", aiResilience.chatStateName());

        chat.transitionToClosedState();
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState());
        assertEquals("CLOSED", aiResilience.chatStateName());
        assertSame(chat, registry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER));
    }
}
