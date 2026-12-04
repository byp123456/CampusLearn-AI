package com.campuslearn.recommend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 推荐模块业务配置（{@code app.recommend.*}，M3 T3.2/T3.4）。
 *
 * <p>口径（{@code docs/spec/M3-recommend.md} §7.1）：
 * {@code limit} 默认 5、上限 10（超限收敛）；候选量 = limit × 倍数（上限 {@code CourseRecommendApi.MAX_CANDIDATES}）；
 * 画像最近学习课程最多取 {@code max-recent-courses} 门做相似度（避免请求/查询膨胀）。
 *
 * @param defaultLimit         默认条数（契约 §7.1 默认 5）
 * @param maxLimit             单次上限（契约 §7.1 ≤10；超限收敛而非报错）
 * @param candidateMultiplier  候选池倍数（limit×倍数，给标签/专业/相似打分留选择空间）
 * @param maxAccessibleCourses 排除已开通课程的查询上限（LearningAccessApi 硬上限 200）
 * @param maxRecentCourses     行为相似最多使用的画像最近课程数
 */
@ConfigurationProperties(prefix = "app.recommend")
public record RecommendProperties(
        @DefaultValue("5") int defaultLimit,
        @DefaultValue("10") int maxLimit,
        @DefaultValue("3") int candidateMultiplier,
        @DefaultValue("200") int maxAccessibleCourses,
        @DefaultValue("10") int maxRecentCourses) {

    public static final int DEFAULT_LIMIT = 5;
    public static final int MAX_LIMIT = 10;
    public static final int DEFAULT_CANDIDATE_MULTIPLIER = 3;
    public static final int MAX_ACCESSIBLE_COURSES_LIMIT = 200;
    public static final int MAX_RECENT_COURSES_LIMIT = 20;

    public RecommendProperties {
        defaultLimit = clamp(defaultLimit, 1, MAX_LIMIT, DEFAULT_LIMIT);
        maxLimit = clamp(maxLimit, 1, MAX_LIMIT, MAX_LIMIT);
        candidateMultiplier = clamp(candidateMultiplier, 1, 10, DEFAULT_CANDIDATE_MULTIPLIER);
        maxAccessibleCourses = clamp(maxAccessibleCourses, 1, MAX_ACCESSIBLE_COURSES_LIMIT, MAX_ACCESSIBLE_COURSES_LIMIT);
        maxRecentCourses = clamp(maxRecentCourses, 1, MAX_RECENT_COURSES_LIMIT, 10);
    }

    /** 请求 limit 收敛：小于 1 属于非法参数（由 Service 抛 1001）；超过 maxLimit 收敛。 */
    public int clampLimit(int requested) {
        return Math.min(requested, maxLimit);
    }

    private static int clamp(int value, int min, int max, int defaultValue) {
        if (value < min || value > max) {
            return defaultValue;
        }
        return value;
    }
}
