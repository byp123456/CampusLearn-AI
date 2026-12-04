package com.campuslearn.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 业务侧推荐 LLM 重排 / 解释缓存配置（{@code app.ai.recommend.*}，M3 T3.6 / D-M3-04，G5 修复轮）。
 *
 * <p>口径（{@code docs/spec/M3-recommend.md} §7.1/§7.3 + G5 MAJ-01/02 修复）：
 * <ul>
 *   <li><b>主响应不再同步等待 LLM</b>：{@code GET /api/v1/recommendations} 只做规则召回，
 *       LLM 解释走<b>异步 + Redis 缓存</b>；首次请求 {@code explainAvailable=false}、后续命中缓存为 true；</li>
 *   <li><b>异步预算</b> {@code async-budget-ms}（默认 3000ms，后台线程等待上限，不阻塞主响应）；
 *       超时计入独立熔断失败（{@code aiServiceRecommend}），不写缓存；</li>
 *   <li><b>缓存 TTL</b> {@code explain-cache-ttl-seconds}（默认 300s）：key 含
 *       userId/scene/courseId/itemIds 摘要，items 变化自动 miss；</li>
 *   <li><b>防抖</b> {@code dedupe-seconds}（默认 10s，Redis SETNX）：同 key 短时重复请求不重复提交 AI 调用；</li>
 *   <li><b>独立熔断</b>：failureRate 50% / 窗口 20 / open 30s，并<b>慢调用阈值</b>
 *       {@code slow-call-duration-ms}（默认 3000ms）/ {@code slow-call-rate-threshold} 50%：
 *       默认与异步预算对齐且高于真实重排 P95（G5 修复轮实测 1852–2248ms），正常延迟不计慢调用；
 *       超时/异常在预算处计失败，慢调用只兜住 &gt;3s 的异常慢响应（G5 r2 NEW-MAJ-01 校准）</li>
 *   <li>失败只丢解释：规则 items 仍非空（REC-03 不空推荐/不 5xx）。</li>
 * </ul>
 *
 * @param enabled                 重排总开关（false=跳过 AI 调用与异步任务，只返回规则结果；排障/压测用）
 * @param asyncBudgetMs           异步重排预算（毫秒，100–15000；默认 3000；超时计入 CB 失败且不写缓存）
 * @param maxCandidates           单次最多重排候选数（≤10，与 ai-service 契约一致）
 * @param explainCacheTtlSeconds  解释缓存 TTL（秒，10–86400；默认 300）
 * @param dedupeSeconds           同 key 异步任务防抖 TTL（秒，1–300；默认 10）
 * @param asyncExecutor           异步执行器有界参数（线程数/队列容量；满则拒绝并 warn）
 * @param circuitBreaker          独立熔断参数（手动 Resilience4j CircuitBreaker）
 */
@ConfigurationProperties(prefix = "app.ai.recommend")
public record RecommendRerankProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("3000") int asyncBudgetMs,
        @DefaultValue("10") int maxCandidates,
        @DefaultValue("300") int explainCacheTtlSeconds,
        @DefaultValue("10") int dedupeSeconds,
        @DefaultValue AsyncExecutor asyncExecutor,
        @DefaultValue CircuitBreakerDefault circuitBreaker) {

    public static final int DEFAULT_ASYNC_BUDGET_MS = 3_000;
    public static final int MIN_ASYNC_BUDGET_MS = 100;
    public static final int MAX_ASYNC_BUDGET_MS = 15_000;
    public static final int DEFAULT_EXPLAIN_CACHE_TTL_SECONDS = 300;
    public static final int DEFAULT_DEDUPE_SECONDS = 10;
    /** 契约 §11.2：候选 ≤10。 */
    public static final int MAX_CANDIDATES_LIMIT = 10;

    public RecommendRerankProperties {
        asyncBudgetMs = clamp(asyncBudgetMs, MIN_ASYNC_BUDGET_MS, MAX_ASYNC_BUDGET_MS, DEFAULT_ASYNC_BUDGET_MS);
        maxCandidates = clamp(maxCandidates, 1, MAX_CANDIDATES_LIMIT, MAX_CANDIDATES_LIMIT);
        explainCacheTtlSeconds = clamp(explainCacheTtlSeconds, 1, 86_400, DEFAULT_EXPLAIN_CACHE_TTL_SECONDS);
        dedupeSeconds = clamp(dedupeSeconds, 1, 300, DEFAULT_DEDUPE_SECONDS);
        asyncExecutor = asyncExecutor == null ? AsyncExecutor.defaults() : asyncExecutor;
        circuitBreaker = circuitBreaker == null ? CircuitBreakerDefault.defaults() : circuitBreaker;
    }

    /**
     * 异步重排执行器有界参数（专用线程池，满则丢弃并 warn，绝不回压主响应线程）。
     *
     * @param poolSize      并发线程数（1–32；默认 4）
     * @param queueCapacity 等待队列容量（1–1000；默认 64）
     */
    public record AsyncExecutor(
            @DefaultValue("4") int poolSize,
            @DefaultValue("64") int queueCapacity) {

        public static final int DEFAULT_POOL_SIZE = 4;
        public static final int DEFAULT_QUEUE_CAPACITY = 64;

        public AsyncExecutor {
            poolSize = clamp(poolSize, 1, 32, DEFAULT_POOL_SIZE);
            queueCapacity = clamp(queueCapacity, 1, 1_000, DEFAULT_QUEUE_CAPACITY);
        }

        static AsyncExecutor defaults() {
            return new AsyncExecutor(DEFAULT_POOL_SIZE, DEFAULT_QUEUE_CAPACITY);
        }
    }

    /**
     * 推荐重排独立熔断参数，默认对齐 M3 Spec §7.3 / D-M3-04（G5 MAJ-02 修复；G5 r2 NEW-MAJ-01 校准）：
     * failureRate 50%、滑动窗口 20、minimumCalls 10、open 30s；
     * <b>慢调用阈值默认 3000ms / 慢调用占比 50%</b>——与异步预算（3000ms）对齐、高于真实重排 P95
     * （G5 修复轮实测正常重排 1852–2248ms）。旧默认 1200ms 低于真实延迟，会让“正常慢而成功”在
     * minimumCalls=10 后以 100% 慢调用率误开闸 → CB 稳态 OPEN、解释缓存长期冷（NEW-MAJ-01）；
     * 校准后正常延迟不再计慢调用，超时/异常仍在 3000ms 预算处计失败并可开闸。
     *
     * @param failureRateThreshold        失败率阈值（%）
     * @param slidingWindowSize           滑动窗口（COUNT_BASED）
     * @param minimumNumberOfCalls        最小调用数（窗口内样本足够才判定）
     * @param openStateSeconds            open 持续时间（秒）
     * @param permittedCallsInHalfOpenState half-open 允许探测数
     * @param slowCallDurationMs          慢调用阈值（毫秒；默认 3000，须高于真实重排 P95，与异步预算对齐）
     * @param slowCallRateThreshold       慢调用占比阈值（%）
     */
    public record CircuitBreakerDefault(
            @DefaultValue("50") float failureRateThreshold,
            @DefaultValue("20") int slidingWindowSize,
            @DefaultValue("10") int minimumNumberOfCalls,
            @DefaultValue("30") int openStateSeconds,
            @DefaultValue("3") int permittedCallsInHalfOpenState,
            @DefaultValue("3000") int slowCallDurationMs,
            @DefaultValue("50") float slowCallRateThreshold) {

        public static final float DEFAULT_FAILURE_RATE_THRESHOLD = 50.0f;
        public static final int DEFAULT_SLIDING_WINDOW_SIZE = 20;
        public static final int DEFAULT_MINIMUM_NUMBER_OF_CALLS = 10;
        public static final int DEFAULT_OPEN_STATE_SECONDS = 30;
        public static final int DEFAULT_PERMITTED_CALLS_IN_HALF_OPEN_STATE = 3;
        public static final int DEFAULT_SLOW_CALL_DURATION_MS = 3_000;
        public static final float DEFAULT_SLOW_CALL_RATE_THRESHOLD = 50.0f;

        public CircuitBreakerDefault {
            failureRateThreshold = clampRate(failureRateThreshold, DEFAULT_FAILURE_RATE_THRESHOLD);
            slidingWindowSize = clamp(slidingWindowSize, 2, 1000, DEFAULT_SLIDING_WINDOW_SIZE);
            minimumNumberOfCalls = clamp(minimumNumberOfCalls, 1, slidingWindowSize,
                    Math.min(DEFAULT_MINIMUM_NUMBER_OF_CALLS, slidingWindowSize));
            openStateSeconds = clamp(openStateSeconds, 1, 3600, DEFAULT_OPEN_STATE_SECONDS);
            permittedCallsInHalfOpenState = clamp(permittedCallsInHalfOpenState, 1, slidingWindowSize,
                    Math.min(DEFAULT_PERMITTED_CALLS_IN_HALF_OPEN_STATE, slidingWindowSize));
            slowCallDurationMs = clamp(slowCallDurationMs, 1, 600_000, DEFAULT_SLOW_CALL_DURATION_MS);
            slowCallRateThreshold = clampRate(slowCallRateThreshold, DEFAULT_SLOW_CALL_RATE_THRESHOLD);
        }

        static CircuitBreakerDefault defaults() {
            return new CircuitBreakerDefault(DEFAULT_FAILURE_RATE_THRESHOLD, DEFAULT_SLIDING_WINDOW_SIZE,
                    DEFAULT_MINIMUM_NUMBER_OF_CALLS, DEFAULT_OPEN_STATE_SECONDS,
                    DEFAULT_PERMITTED_CALLS_IN_HALF_OPEN_STATE, DEFAULT_SLOW_CALL_DURATION_MS,
                    DEFAULT_SLOW_CALL_RATE_THRESHOLD);
        }

        private static float clampRate(float value, float defaultValue) {
            return value < 1f || value > 100f ? defaultValue : value;
        }
    }

    private static int clamp(int value, int min, int max, int defaultValue) {
        if (value < min || value > max) {
            return defaultValue;
        }
        return value;
    }
}
