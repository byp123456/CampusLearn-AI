package com.campuslearn.ai.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 业务侧 AI 答疑熔断装配（M2 T2.9 / {@code docs/spec/M2-ai-chat.md} §8.5、D-M2-06）。
 *
 * <p>选择<b>手动 {@link CircuitBreaker}</b>（Resilience4j core）而非 {@code @CircuitBreaker} 注解：
 * <ul>
 *   <li>不引入 Spring AOP/代理，避免与既有事务/安全代理叠加；</li>
 *   <li>降级逻辑与 {@code circuitState} 回填在 Service 中显式可见、可单测（CallNotPermittedException 路径）；</li>
 *   <li>只新增 {@code resilience4j-circuitbreaker}（无 Spring 依赖），不改变 M0 既有运行形态。</li>
 * </ul>
 *
 * <p>熔断名固定 {@value #CIRCUIT_BREAKER_NAME}（契约 §12.2 指标命名口径），参数由
 * {@code app.ai.chat.circuit-breaker.*} 覆盖；connect/read 超时已由 {@link com.campuslearn.ai.client.InternalAiClient}
 * 的持有超时保证，本熔断只负责失败率/慢调用与 open 期间快速降级。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiChatProperties.class)
public class AiChatResilienceConfig {

    /** 契约 §12.2：{@code ai_circuit_breaker_state{name="aiServiceChat"}}。 */
    public static final String CIRCUIT_BREAKER_NAME = "aiServiceChat";

    @Bean
    public CircuitBreaker aiServiceChatCircuitBreaker(AiChatProperties properties) {
        AiChatProperties.CircuitBreaker config = properties.circuitBreaker();
        CircuitBreakerConfig circuitBreakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(config.slidingWindowSize())
                .minimumNumberOfCalls(config.minimumNumberOfCalls())
                .failureRateThreshold(config.failureRateThreshold())
                .slowCallRateThreshold(config.slowCallRateThreshold())
                .slowCallDurationThreshold(Duration.ofMillis(config.slowCallDurationMs()))
                .waitDurationInOpenState(Duration.ofSeconds(config.openStateSeconds()))
                .permittedNumberOfCallsInHalfOpenState(config.permittedCallsInHalfOpenState())
                .build();
        CircuitBreaker circuitBreaker = CircuitBreaker.of(CIRCUIT_BREAKER_NAME, circuitBreakerConfig);
        log.info("AI 答疑熔断器装配完成 name={} failureRate={}% window={} minCalls={} slowCall={}ms/{}% openState={}s",
                circuitBreaker.getName(),
                circuitBreakerConfig.getFailureRateThreshold(),
                circuitBreakerConfig.getSlidingWindowSize(),
                circuitBreakerConfig.getMinimumNumberOfCalls(),
                circuitBreakerConfig.getSlowCallDurationThreshold().toMillis(),
                circuitBreakerConfig.getSlowCallRateThreshold(),
                config.openStateSeconds());
        return circuitBreaker;
    }
}
