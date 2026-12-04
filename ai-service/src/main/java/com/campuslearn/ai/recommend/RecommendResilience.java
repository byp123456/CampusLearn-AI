package com.campuslearn.ai.recommend;

import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * ai-service 推荐重排韧性组件（M3 T3.6 / M3 Spec §7.3）。
 *
 * <p>独立熔断实例 {@value #RERANK_CIRCUIT_BREAKER}（failureRate 50%/窗口 20/open 30s，
 * 来自 {@code resilience4j.circuitbreaker.instances}）：
 * <ul>
 *   <li>只包裹 ChatModel 调用，<b>不重试</b>；熔断 OPEN 时 {@code executeSupplier} 抛
 *       {@code CallNotPermittedException}，由 {@link RecommendRerankService} 捕获后返回 200 兜底
 *       （原候选顺序 + 无解释），不抛 5xx；</li>
 *   <li>与答疑的 {@code dashscope-chat} 完全隔离，推荐模型故障不影响答疑，反之亦然；</li>
 *   <li>禁止用 {@code synchronized} 包裹阻塞调用（RED-07）。</li>
 * </ul>
 */
@Slf4j
@Component
public class RecommendResilience {

    /** 推荐重排独立熔断实例名（application.yml）。 */
    public static final String RERANK_CIRCUIT_BREAKER = "dashscope-rerank";

    private final CircuitBreaker rerankCircuitBreaker;

    public RecommendResilience(CircuitBreakerRegistry circuitBreakerRegistry) {
        this.rerankCircuitBreaker = circuitBreakerRegistry.circuitBreaker(RERANK_CIRCUIT_BREAKER);
        this.rerankCircuitBreaker.getEventPublisher().onStateTransition(event ->
                log.warn("circuit breaker {} state transition {} -> {}",
                        event.getCircuitBreakerName(),
                        event.getStateTransition().getFromState(),
                        event.getStateTransition().getToState()));
    }

    /** 经推荐重排熔断器执行模型调用（caller 必须捕获运行时异常并降级）。 */
    public <T> T executeRerank(Supplier<T> supplier) {
        return rerankCircuitBreaker.executeSupplier(supplier);
    }

    /** 当前熔断状态。 */
    public CircuitBreaker.State state() {
        return rerankCircuitBreaker.getState();
    }

    /** 当前熔断状态名（CLOSED/OPEN/HALF_OPEN，日志用）。 */
    public String stateName() {
        return rerankCircuitBreaker.getState().name();
    }

    /** 重置为 CLOSED（降级演练恢复路径/测试隔离）。 */
    public void reset() {
        rerankCircuitBreaker.reset();
    }
}
