package com.campuslearn.ai.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AiChatResilienceConfig} 单测（M2 T2.9）：熔断器名与参数必须对齐 M2 Spec §8.5 / D-M2-06。
 */
class AiChatResilienceConfigTest {

    private final AiChatResilienceConfig config = new AiChatResilienceConfig();

    @Test
    @DisplayName("默认熔断器：name=aiServiceChat，failureRate 50%/窗口 20/慢调用 15s 50%/open 30s")
    void defaultCircuitBreakerFollowsContract() {
        CircuitBreaker circuitBreaker = config.aiServiceChatCircuitBreaker(
                new AiChatProperties(20, 60, 100, 5, "", null, null));

        assertThat(circuitBreaker.getName()).isEqualTo("aiServiceChat");
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        CircuitBreakerConfig circuitBreakerConfig = circuitBreaker.getCircuitBreakerConfig();
        assertThat(circuitBreakerConfig.getSlidingWindowType())
                .isEqualTo(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED);
        assertThat(circuitBreakerConfig.getSlidingWindowSize()).isEqualTo(20);
        assertThat(circuitBreakerConfig.getMinimumNumberOfCalls()).isEqualTo(10);
        assertThat(circuitBreakerConfig.getFailureRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreakerConfig.getSlowCallRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreakerConfig.getSlowCallDurationThreshold()).isEqualTo(Duration.ofSeconds(15));
        assertThat(circuitBreakerConfig.getPermittedNumberOfCallsInHalfOpenState()).isEqualTo(3);
    }

    @Test
    @DisplayName("配置化熔断参数覆盖默认值")
    void customCircuitBreakerConfigIsApplied() {
        CircuitBreaker circuitBreaker = config.aiServiceChatCircuitBreaker(new AiChatProperties(
                20, 60, 100, 5, "", null,
                new AiChatProperties.CircuitBreaker(60f, 10, 4, 5, 3000, 70f, 2)));

        CircuitBreakerConfig circuitBreakerConfig = circuitBreaker.getCircuitBreakerConfig();
        assertThat(circuitBreakerConfig.getSlidingWindowSize()).isEqualTo(10);
        assertThat(circuitBreakerConfig.getMinimumNumberOfCalls()).isEqualTo(4);
        assertThat(circuitBreakerConfig.getFailureRateThreshold()).isEqualTo(60.0f);
        assertThat(circuitBreakerConfig.getSlowCallRateThreshold()).isEqualTo(70.0f);
        assertThat(circuitBreakerConfig.getSlowCallDurationThreshold()).isEqualTo(Duration.ofMillis(3000));
        assertThat(circuitBreakerConfig.getPermittedNumberOfCallsInHalfOpenState()).isEqualTo(2);
    }
}
