package com.campuslearn.ai;

import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.resilience.AiResilience;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ai-service test profile 上下文加载测试（真实 PG test 库 + Redis database=1 + 假 DashScope Key）。
 *
 * <p>同时锁定 M2 Spec §9 配置、T2.8 熔断/超时参数（全部 yml 可配）与 RED-03 边界
 * （classpath 不含 MySQL 驱动、不连业务 MySQL）。
 */
@SpringBootTest
@ActiveProfiles("test")
class AiServiceApplicationTests {

    @Autowired
    private Environment environment;
    @Autowired
    private AiProperties aiProperties;
    @Autowired
    private InternalSignProperties internalSignProperties;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;
    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @DisplayName("test profile 上下文可加载（Flyway 迁移在 test 库执行成功）")
    void contextLoads() {
        assertNotNull(environment);
    }

    @Test
    @DisplayName("仅使用 campuslearn_ai_test（PG test 库），不包含业务 MySQL")
    void usesPgTestDatabaseOnly() {
        String url = environment.getProperty("spring.datasource.url");
        assertNotNull(url);
        assertTrue(url.contains("campuslearn_ai_test"), "datasource url 应为 PG test 库: " + url);
        assertFalse(url.toLowerCase().contains("mysql"), "ai-service 禁止连接业务 MySQL（RED-03）");
    }

    @Test
    @DisplayName("classpath 不含业务 MySQL 驱动（RED-03 边界证据）")
    void noBusinessMysqlDriverOnClasspath() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.mysql.cj.jdbc.Driver"));
    }

    @Test
    @DisplayName("M2 Spec §9 配置锁定：端口 8081 / Redis db1 / app.ai 默认值 / 低置信缓存开关")
    void m2ConfigurationLocked() {
        assertEquals(8081, environment.getProperty("server.port", Integer.class));
        assertEquals(1, environment.getProperty("spring.data.redis.database", Integer.class));

        assertEquals(5, aiProperties.getRag().getTopK());
        assertEquals(0.5d, aiProperties.getRag().getSimilarityThreshold());
        assertEquals(40, aiProperties.getRag().getEfSearch());
        assertEquals(600L, aiProperties.getLowconfCacheTtlSeconds());
        assertTrue(aiProperties.isLowconfCacheEnabled(), "T2.7 低置信缓存开关默认开启");
        assertEquals(800, aiProperties.getChunk().getSize());
        assertEquals(100, aiProperties.getChunk().getOverlap());
        assertEquals("test-chat-model", aiProperties.getModel().getChat());
        assertEquals("test-embedding-model", aiProperties.getModel().getEmbedding());
        // T2.6：温度/max_tokens/FAQ 兜底条数经配置注入（禁止硬编码）
        assertEquals(0.2d, aiProperties.getModel().getTemperature());
        assertEquals(800, aiProperties.getModel().getMaxTokens());
        assertEquals(3, aiProperties.getFallback().getFaqLimit());
    }

    @Test
    @DisplayName("T2.8 熔断参数全部 yml 可配：dashscope-chat/dashscope-embedding 实例配置锁定")
    void resilienceCircuitBreakerConfigurationLocked() {
        CircuitBreaker chat = circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER);
        CircuitBreaker embedding = circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER);

        assertBreakerConfig(chat.getCircuitBreakerConfig());
        assertBreakerConfig(embedding.getCircuitBreakerConfig());
        assertEquals(CircuitBreaker.State.CLOSED, chat.getState());
        assertEquals(CircuitBreaker.State.CLOSED, embedding.getState());

        // §8.5 / T2.14 调优：ai-service→DashScope 读超时（秒）yml/env 可配，默认 20s（原 10s 会截断
        // 真实 qwen-plus P95≈10.2s 的正常慢响应，见 M2-eval-report §11.6）
        assertEquals(20, environment.getProperty("spring.ai.dashscope.read-timeout", Integer.class));
    }

    @Test
    @DisplayName("T2.8 指标：Resilience4j 自带 resilience4j.circuitbreaker.state 保留（含两个实例）")
    void resilienceCircuitBreakerStateMetricExposed() {
        assertFalse(meterRegistry.find("resilience4j.circuitbreaker.state").gauges().isEmpty(),
                "必须保留 Resilience4j 自带熔断状态指标");
        assertTrue(hasCircuitBreakerStateGauge(AiResilience.CHAT_CIRCUIT_BREAKER),
                "指标应包含 dashscope-chat");
        assertTrue(hasCircuitBreakerStateGauge(AiResilience.EMBEDDING_CIRCUIT_BREAKER),
                "指标应包含 dashscope-embedding");
    }

    @Test
    @DisplayName("test profile 内部签名配置生效（±300s / caller / 双密钥）")
    void internalSignConfigurationFromTestProfile() {
        assertEquals("test-internal-sign-secret", internalSignProperties.getSecret());
        assertEquals("test-internal-sign-secret-next", internalSignProperties.getSecretNext());
        assertEquals(300L, internalSignProperties.getTimestampWindowSeconds());
        assertEquals("business-monolith", internalSignProperties.getAllowedCaller());
    }

    private void assertBreakerConfig(CircuitBreakerConfig config) {
        assertEquals(50.0f, config.getFailureRateThreshold(), 1e-6);
        assertEquals(20, config.getSlidingWindowSize());
        assertEquals(10, config.getMinimumNumberOfCalls());
        // Resilience4j 2.x 以 IntervalFunction 表达 open 状态的等待时长（固定 30s）
        assertEquals(Duration.ofSeconds(30).toMillis(),
                config.getWaitIntervalFunctionInOpenState().apply(1));
        assertEquals(3, config.getPermittedNumberOfCallsInHalfOpenState());
        // T2.14 调优：慢调用阈值 5s→15s（真实 P95≈10.2s，5s 会误开熔断；失败率 50% 仍可开门）
        assertEquals(Duration.ofSeconds(15), config.getSlowCallDurationThreshold());
        assertEquals(50.0f, config.getSlowCallRateThreshold(), 1e-6);
    }

    private boolean hasCircuitBreakerStateGauge(String breakerName) {
        return meterRegistry.find("resilience4j.circuitbreaker.state").gauges().stream()
                .anyMatch(gauge -> breakerName.equals(gauge.getId().getTag("name")));
    }
}
