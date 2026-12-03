package com.campuslearn.ai.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * ai-service 韧性组件（T2.8；Spec §8.5 / AGENTS §6.2）：DashScope 模型与 embedding 两个独立熔断器。
 *
 * <ul>
 *   <li>实例名：{@code dashscope-chat}（ChatModel 调用）、{@code dashscope-embedding}（query embedding 调用）；</li>
 *   <li>参数全部来自 {@code application.yml} 的 {@code resilience4j.circuitbreaker.*}（failureRate 50%、
 *       slidingWindow 20、minimumCalls 10、open 30s、half-open 3、slowCall 15s/50%），禁止硬编码；</li>
 *   <li>统一用 {@link CircuitBreaker#executeSupplier(Supplier)} 包裹远程调用——<b>禁止 synchronized</b>
 *       包裹阻塞调用（RED-07），Java 21 虚拟线程下不 pin 载体线程；</li>
 *   <li>熔断 OPEN 时 `executeSupplier` 抛 {@code CallNotPermittedException}，由 {@code ChatService}
 *       捕获后走 FAQ/NONE 兜底并回填 {@code circuitState=OPEN}（AC-M2-05）。</li>
 * </ul>
 */
@Slf4j
@Component
public class AiResilience {

    /** ChatModel（DashScope chat）熔断实例名。 */
    public static final String CHAT_CIRCUIT_BREAKER = "dashscope-chat";
    /** Embedding（DashScope text-embedding）熔断实例名。 */
    public static final String EMBEDDING_CIRCUIT_BREAKER = "dashscope-embedding";

    private final CircuitBreaker chatCircuitBreaker;
    private final CircuitBreaker embeddingCircuitBreaker;

    public AiResilience(CircuitBreakerRegistry circuitBreakerRegistry) {
        this.chatCircuitBreaker = circuitBreakerRegistry.circuitBreaker(CHAT_CIRCUIT_BREAKER);
        this.embeddingCircuitBreaker = circuitBreakerRegistry.circuitBreaker(EMBEDDING_CIRCUIT_BREAKER);
        // 状态迁移日志便于降级演练/排障串联 traceId（事件本身不含用户 query）
        this.chatCircuitBreaker.getEventPublisher().onStateTransition(event ->
                log.warn("circuit breaker {} state transition {} -> {}",
                        event.getCircuitBreakerName(),
                        event.getStateTransition().getFromState(),
                        event.getStateTransition().getToState()));
        this.embeddingCircuitBreaker.getEventPublisher().onStateTransition(event ->
                log.warn("circuit breaker {} state transition {} -> {}",
                        event.getCircuitBreakerName(),
                        event.getStateTransition().getFromState(),
                        event.getStateTransition().getToState()));
    }

    /** 经 chat 熔断器执行模型调用。 */
    public <T> T executeChat(Supplier<T> supplier) {
        return chatCircuitBreaker.executeSupplier(supplier);
    }

    /** 经 embedding 熔断器执行向量化调用。 */
    public <T> T executeEmbedding(Supplier<T> supplier) {
        return embeddingCircuitBreaker.executeSupplier(supplier);
    }

    /** chat 熔断器状态。 */
    public CircuitBreaker.State chatState() {
        return chatCircuitBreaker.getState();
    }

    /** embedding 熔断器状态。 */
    public CircuitBreaker.State embeddingState() {
        return embeddingCircuitBreaker.getState();
    }

    /** chat 熔断器状态名（CLOSED/OPEN/HALF_OPEN；health 组件用）。 */
    public String chatStateName() {
        return chatCircuitBreaker.getState().name();
    }

    /** embedding 熔断器状态名（CLOSED/OPEN/HALF_OPEN；health 组件用）。 */
    public String embeddingStateName() {
        return embeddingCircuitBreaker.getState().name();
    }

    /** 重置两个熔断器为 CLOSED（降级演练恢复路径/测试隔离）。 */
    public void reset() {
        chatCircuitBreaker.reset();
        embeddingCircuitBreaker.reset();
    }
}
