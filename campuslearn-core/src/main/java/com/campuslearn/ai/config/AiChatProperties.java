package com.campuslearn.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI 答疑公网接口配置（{@code app.ai.chat.*}，M2 T2.9）。
 *
 * <p>口径：{@code Implements.md} §1.7（答疑 20 次/分钟/用户，令牌桶）、§6.1、§8.3；
 * {@code docs/spec/M2-ai-chat.md} §8.5（业务→ai-service 熔断 failureRate 50%/窗口 20/open 30s）、§9。
 * 所有值均可由环境变量覆盖，禁止硬编码密钥；{@code model} 为空表示<b>由 ai-service
 * {@code app.ai.model.chat} 决定</b>（AGENTS §6.2：模型名不得硬编码在业务代码）。
 *
 * @param rateLimitPerMinute     答疑限流阈值（次/分钟/用户，契约 §1.7 默认 20）
 * @param rateLimitWindowSeconds 限流窗口秒数（令牌桶容量/窗口，默认 60）
 * @param maxAccessibleCourses   传给 ai-service 的可访问课程上限（防止请求体膨胀；硬上限 200）
 * @param hotCoursesSize         降级时附带的“热门上架课程”条数（≤5，硬上限 20）
 * @param model                  可选模型覆写（空=交给 ai-service 默认配置，禁止硬编码）
 * @param fallback               兜底文案
 * @param circuitBreaker         业务→ai-service 熔断参数（手动 Resilience4j CircuitBreaker）
 */
@ConfigurationProperties(prefix = "app.ai.chat")
public record AiChatProperties(
        @DefaultValue("20") int rateLimitPerMinute,
        @DefaultValue("60") int rateLimitWindowSeconds,
        @DefaultValue("100") int maxAccessibleCourses,
        @DefaultValue("5") int hotCoursesSize,
        @DefaultValue("") String model,
        @DefaultValue Fallback fallback,
        @DefaultValue CircuitBreaker circuitBreaker) {

    /** 可访问课程硬上限（请求体/检索范围防护）。 */
    public static final int MAX_ACCESSIBLE_COURSES_LIMIT = 200;
    /** 热门课程硬上限（契约 §8.3 降级展示 ≤5，防御性放大到 20 但仍受配置控制）。 */
    public static final int MAX_HOT_COURSES_LIMIT = 20;
    /** 限流窗口硬上限（防止误配置成超长窗口）。 */
    public static final int MAX_RATE_LIMIT_WINDOW_SECONDS = 3600;

    public static final int DEFAULT_RATE_LIMIT_PER_MINUTE = 20;
    public static final int DEFAULT_RATE_LIMIT_WINDOW_SECONDS = 60;
    public static final int DEFAULT_MAX_ACCESSIBLE_COURSES = 100;
    public static final int DEFAULT_HOT_COURSES_SIZE = 5;
    public static final String DEFAULT_AI_BUSY_ANSWER =
            "AI 服务当前繁忙，本次未能生成可靠回答；已为你展示热门课程，请稍后重试。";

    public AiChatProperties {
        rateLimitPerMinute = rateLimitPerMinute > 0 ? rateLimitPerMinute : DEFAULT_RATE_LIMIT_PER_MINUTE;
        rateLimitWindowSeconds = clamp(rateLimitWindowSeconds, 1, MAX_RATE_LIMIT_WINDOW_SECONDS,
                DEFAULT_RATE_LIMIT_WINDOW_SECONDS);
        maxAccessibleCourses = clamp(maxAccessibleCourses, 1, MAX_ACCESSIBLE_COURSES_LIMIT,
                DEFAULT_MAX_ACCESSIBLE_COURSES);
        hotCoursesSize = clamp(hotCoursesSize, 0, MAX_HOT_COURSES_LIMIT, DEFAULT_HOT_COURSES_SIZE);
        model = model == null ? "" : model.trim();
        fallback = fallback == null ? Fallback.defaults() : fallback;
        circuitBreaker = circuitBreaker == null ? CircuitBreaker.defaults() : circuitBreaker;
    }

    /** 配置化模型覆写；空白表示不覆写（返回 null 且不进入内部请求体）。 */
    public String modelOrNull() {
        return model.isBlank() ? null : model;
    }

    /** 降级文案（模板/配置可覆盖）。 */
    public record Fallback(@DefaultValue(DEFAULT_AI_BUSY_ANSWER) String aiBusyAnswer) {

        public Fallback {
            aiBusyAnswer = (aiBusyAnswer == null || aiBusyAnswer.isBlank())
                    ? DEFAULT_AI_BUSY_ANSWER : aiBusyAnswer.trim();
        }

        static Fallback defaults() {
            return new Fallback(DEFAULT_AI_BUSY_ANSWER);
        }
    }

    /**
     * 业务→ai-service 熔断参数，默认对齐 M2 Spec §8.5 / D-M2-06：
     * failureRate 50%、滑动窗口 20、慢调用 15s 占比 50%、open 30s。
     *
     * <p>R-2b（2026-12-03）：慢调用阈值由 5s 调整为 15s，必须大于真实 AI 答疑 P50/P95
     * （T2.14 实测 P50≈7s、P95≈12s），否则正常慢响应会被计为慢调用，约 10 次调用后误 OPEN。
     *
     * <p>{@code minimumNumberOfCalls} 默认 10（窗口 20 下需有足够样本才判定），可配置。
     */
    public record CircuitBreaker(
            @DefaultValue("50") float failureRateThreshold,
            @DefaultValue("20") int slidingWindowSize,
            @DefaultValue("10") int minimumNumberOfCalls,
            @DefaultValue("30") int openStateSeconds,
            @DefaultValue("15000") int slowCallDurationMs,
            @DefaultValue("50") float slowCallRateThreshold,
            @DefaultValue("3") int permittedCallsInHalfOpenState) {

        public static final float DEFAULT_FAILURE_RATE_THRESHOLD = 50.0f;
        public static final int DEFAULT_SLIDING_WINDOW_SIZE = 20;
        public static final int DEFAULT_MINIMUM_NUMBER_OF_CALLS = 10;
        public static final int DEFAULT_OPEN_STATE_SECONDS = 30;
        public static final int DEFAULT_SLOW_CALL_DURATION_MS = 15_000;
        public static final float DEFAULT_SLOW_CALL_RATE_THRESHOLD = 50.0f;
        public static final int DEFAULT_PERMITTED_CALLS_IN_HALF_OPEN_STATE = 3;

        public CircuitBreaker {
            failureRateThreshold = clampRate(failureRateThreshold, DEFAULT_FAILURE_RATE_THRESHOLD);
            slidingWindowSize = clamp(slidingWindowSize, 2, 1000, DEFAULT_SLIDING_WINDOW_SIZE);
            minimumNumberOfCalls = clamp(minimumNumberOfCalls, 1, slidingWindowSize,
                    Math.min(DEFAULT_MINIMUM_NUMBER_OF_CALLS, slidingWindowSize));
            openStateSeconds = clamp(openStateSeconds, 1, 3600, DEFAULT_OPEN_STATE_SECONDS);
            slowCallDurationMs = clamp(slowCallDurationMs, 1, 600_000, DEFAULT_SLOW_CALL_DURATION_MS);
            slowCallRateThreshold = clampRate(slowCallRateThreshold, DEFAULT_SLOW_CALL_RATE_THRESHOLD);
            permittedCallsInHalfOpenState = clamp(permittedCallsInHalfOpenState, 1, slidingWindowSize,
                    Math.min(DEFAULT_PERMITTED_CALLS_IN_HALF_OPEN_STATE, slidingWindowSize));
        }

        static CircuitBreaker defaults() {
            return new CircuitBreaker(DEFAULT_FAILURE_RATE_THRESHOLD, DEFAULT_SLIDING_WINDOW_SIZE,
                    DEFAULT_MINIMUM_NUMBER_OF_CALLS, DEFAULT_OPEN_STATE_SECONDS,
                    DEFAULT_SLOW_CALL_DURATION_MS, DEFAULT_SLOW_CALL_RATE_THRESHOLD,
                    DEFAULT_PERMITTED_CALLS_IN_HALF_OPEN_STATE);
        }

        private static float clampRate(float value, float defaultValue) {
            if (value < 1f || value > 100f) {
                return defaultValue;
            }
            return value;
        }
    }

    private static int clamp(int value, int min, int max, int defaultValue) {
        if (value < min || value > max) {
            return defaultValue;
        }
        return value;
    }
}
