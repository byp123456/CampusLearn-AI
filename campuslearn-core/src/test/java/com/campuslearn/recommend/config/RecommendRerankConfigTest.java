package com.campuslearn.recommend.config;

import com.campuslearn.ai.config.RecommendRerankConfig;
import com.campuslearn.ai.config.RecommendRerankProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 推荐重排配置/熔断装配单测（M3 T3.6 / D-M3-04；G5 MAJ-01/02 修复轮）。
 *
 * <p>锁定：异步预算 3000ms、候选 ≤10、解释缓存 TTL 300s、防抖 10s、异步执行器有界 4/64；
 * 独立熔断实例名 {@code aiServiceRecommend}（failureRate 50%/窗口 20/open 30s
 * + <b>慢调用阈值 3000ms/占比 50%</b>，G5 r2 NEW-MAJ-01 校准：高于实测真实重排 1852–2248ms，
 * 避免正常延迟在 10 次 minCalls 后被误判慢调用 → CB 稳态 OPEN；与答疑 {@code aiServiceChat} 隔离）；配置越界自动收敛。
 */
class RecommendRerankConfigTest {

    @Test
    @DisplayName("默认配置：异步预算 3000ms、候选 10、缓存 TTL 300s、防抖 10s、执行器 4/64、CB 慢调用 3000ms")
    void defaults() {
        RecommendRerankProperties properties = new RecommendRerankProperties(
                true, RecommendRerankProperties.DEFAULT_ASYNC_BUDGET_MS,
                RecommendRerankProperties.MAX_CANDIDATES_LIMIT,
                RecommendRerankProperties.DEFAULT_EXPLAIN_CACHE_TTL_SECONDS,
                RecommendRerankProperties.DEFAULT_DEDUPE_SECONDS, null, null);

        assertThat(properties.enabled()).isTrue();
        assertThat(properties.asyncBudgetMs()).isEqualTo(3_000);
        assertThat(properties.maxCandidates()).isEqualTo(10);
        assertThat(properties.explainCacheTtlSeconds()).isEqualTo(300);
        assertThat(properties.dedupeSeconds()).isEqualTo(10);
        assertThat(properties.asyncExecutor().poolSize()).isEqualTo(4);
        assertThat(properties.asyncExecutor().queueCapacity()).isEqualTo(64);
        assertThat(properties.circuitBreaker().failureRateThreshold()).isEqualTo(50.0f);
        assertThat(properties.circuitBreaker().slidingWindowSize()).isEqualTo(20);
        assertThat(properties.circuitBreaker().minimumNumberOfCalls()).isEqualTo(10);
        assertThat(properties.circuitBreaker().openStateSeconds()).isEqualTo(30);
        // G5 r2 NEW-MAJ-01：慢调用阈值 3000ms（=异步预算），必须高于实测真实重排 1852–2248ms
        assertThat(properties.circuitBreaker().slowCallDurationMs()).isEqualTo(3_000);
        assertThat(properties.circuitBreaker().slowCallRateThreshold()).isEqualTo(50.0f);
    }

    @Test
    @DisplayName("越界配置收敛：预算/候选数/TTL/防抖/执行器/CB 回到安全默认值")
    void outOfRangeValuesAreClamped() {
        RecommendRerankProperties properties = new RecommendRerankProperties(
                true, 0, 99, 0, 0,
                new RecommendRerankProperties.AsyncExecutor(0, 0),
                new RecommendRerankProperties.CircuitBreakerDefault(0f, 1, 999, 0, 0, 0, 0f));

        assertThat(properties.asyncBudgetMs()).isEqualTo(RecommendRerankProperties.DEFAULT_ASYNC_BUDGET_MS);
        assertThat(properties.maxCandidates()).isEqualTo(RecommendRerankProperties.MAX_CANDIDATES_LIMIT);
        assertThat(properties.explainCacheTtlSeconds())
                .isEqualTo(RecommendRerankProperties.DEFAULT_EXPLAIN_CACHE_TTL_SECONDS);
        assertThat(properties.dedupeSeconds()).isEqualTo(RecommendRerankProperties.DEFAULT_DEDUPE_SECONDS);
        assertThat(properties.asyncExecutor().poolSize()).isEqualTo(4);
        assertThat(properties.asyncExecutor().queueCapacity()).isEqualTo(64);
        assertThat(properties.circuitBreaker().failureRateThreshold()).isEqualTo(50.0f);
        assertThat(properties.circuitBreaker().slidingWindowSize()).isEqualTo(20);
        assertThat(properties.circuitBreaker().minimumNumberOfCalls()).isEqualTo(10);
        assertThat(properties.circuitBreaker().openStateSeconds()).isEqualTo(30);
        assertThat(properties.circuitBreaker().slowCallDurationMs()).isEqualTo(3_000);
        assertThat(properties.circuitBreaker().slowCallRateThreshold()).isEqualTo(50.0f);
    }

    @Test
    @DisplayName("熔断装配：独立实例名 aiServiceRecommend + 慢调用 3000ms/50%；两个执行器可用且有界")
    void circuitBreakerWiring() {
        RecommendRerankConfig config = new RecommendRerankConfig();
        RecommendRerankProperties properties = new RecommendRerankProperties(true, 3000, 10, 300, 10, null, null);

        CircuitBreaker circuitBreaker = config.aiServiceRecommendCircuitBreaker(properties);
        assertThat(circuitBreaker.getName()).isEqualTo("aiServiceRecommend");
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(circuitBreaker.getCircuitBreakerConfig().getSlidingWindowSize()).isEqualTo(20);
        assertThat(circuitBreaker.getCircuitBreakerConfig().getFailureRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.getCircuitBreakerConfig().getSlowCallRateThreshold()).isEqualTo(50.0f);
        // G5 r2 NEW-MAJ-01 配置绑定断言：阈值必须高于实测真实重排延迟（1852–2248ms）并与异步预算对齐，
        // 否则正常延迟在 10 次 minCalls 后被计为慢调用 → CB 稳态 OPEN、解释缓存长期冷。
        assertThat(circuitBreaker.getCircuitBreakerConfig().getSlowCallDurationThreshold())
                .isGreaterThan(Duration.ofMillis(2_248))
                .isEqualTo(Duration.ofMillis(properties.asyncBudgetMs()))
                .isEqualTo(Duration.ofMillis(3_000));

        ExecutorService executor = config.recommendRerankExecutor(properties);
        try {
            assertThat(executor).isInstanceOf(ThreadPoolExecutor.class);
            ThreadPoolExecutor pool = (ThreadPoolExecutor) executor;
            assertThat(pool.getMaximumPoolSize()).isEqualTo(4);
            assertThat(pool.getQueue().remainingCapacity()).isEqualTo(64);
        } finally {
            executor.shutdownNow();
        }

        try (ExecutorService callExecutor = config.recommendRerankCallExecutor()) {
            assertThat(callExecutor).isNotNull();
        }
    }
}
