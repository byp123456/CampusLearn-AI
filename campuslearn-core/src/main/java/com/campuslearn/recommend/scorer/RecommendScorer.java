package com.campuslearn.recommend.scorer;

import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.recommend.enums.ReasonType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 推荐打分器（M3 T3.2/T3.3；{@code docs/spec/M3-recommend.md} §3.3，D-M3-02/D-M3-03）。
 *
 * <p>纯函数式领域逻辑（无 IO/无 Spring 依赖数据访问），便于单测锁定口径：
 *
 * <pre>
 * 冷启动（无画像）：
 *   score = 0.55 * tagScore + 0.25 * majorScore + 0.20 * hotScore
 *   tagScore   = |interestTags ∩ course.tags| / max(1, |interestTags ∪ course.tags|)
 *   majorScore = (user.major == course.major) ? 1 : 0
 *   hotScore   = 同批候选内 studentCount 的 min-max 归一（全相同 → 0）
 *
 * 行为相似（有画像）：
 *   similarity = 0.50 * tagOverlap(course.tags, recentCourse.tags ∪ tagWeights keys)
 *              + 0.30 * categoryMatch(recentCourse.category)
 *              + 0.20 * tagWeightNorm(course.tags, profile.tagWeights)
 * </pre>
 *
 * <p>稳定排序：score/similarity desc → studentCount desc → courseId asc（D-M3-02）。
 * 理由口径：标签命中 {@code RULE_TAG}；热门/同专业热门 {@code RULE_HOT}；行为相似 {@code SIMILAR_COURSE}；
 * <b>不承诺学习效果</b>，只陈述标签/热门/相似事实。
 */
@Component
public class RecommendScorer {

    /** 冷启动公式权重（D-M3-02，冻结口径）。 */
    public static final double W_TAG = 0.55d;
    public static final double W_MAJOR = 0.25d;
    public static final double W_HOT = 0.20d;

    /** 行为相似公式权重（D-M3-03，冻结口径）。 */
    public static final double W_SIM_TAG = 0.50d;
    public static final double W_SIM_CATEGORY = 0.30d;
    public static final double W_SIM_WEIGHT = 0.20d;

    /** 理由中最多展示的标签数（避免长文本）。 */
    static final int REASON_TAG_LIMIT = 3;

    /**
     * 冷启动打分：兴趣标签/专业/热门归一化 + 稳定排序。
     *
     * @param candidates   同批候选（on-shelf，已排除已开通/当前课程；可空）
     * @param major        用户专业（可空）
     * @param interestTags 用户兴趣标签（可空；大小写不敏感）
     * @return 按分数降序的候选（空候选返回空列表）
     */
    public List<ScoredCourse> coldStart(List<RecommendCourse> candidates, String major, List<String> interestTags) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Set<String> interests = normalizeTags(interestTags);
        int minCount = Integer.MAX_VALUE;
        int maxCount = Integer.MIN_VALUE;
        for (RecommendCourse candidate : candidates) {
            int count = candidate.studentCount();
            minCount = Math.min(minCount, count);
            maxCount = Math.max(maxCount, count);
        }
        List<ScoredCourse> scored = new ArrayList<>(candidates.size());
        for (RecommendCourse candidate : candidates) {
            Set<String> courseTags = normalizeTags(candidate.tags());
            Set<String> matched = intersection(courseTags, interests);
            double tagScore = jaccard(courseTags, interests);
            double majorScore = majorsMatch(major, candidate.major()) ? 1.0d : 0.0d;
            double hotScore = normalizeHot(candidate.studentCount(), minCount, maxCount);
            double score = W_TAG * tagScore + W_MAJOR * majorScore + W_HOT * hotScore;
            ReasonType reasonType = tagScore > 0 ? ReasonType.RULE_TAG : ReasonType.RULE_HOT;
            scored.add(new ScoredCourse(candidate, score, 0.0d, tagScore, majorScore, hotScore,
                    reasonType, coldReason(tagScore, majorScore, matched, major)));
        }
        scored.sort(scoreComparator());
        return scored;
    }

    /**
     * 行为相似打分：recentCourseIds 的 tags/category + tagWeights（D-M3-03）。
     *
     * @param candidates    同批候选（已排除已学/已购/当前课程；可空）
     * @param recentCourses 画像最近学习课程快照（一次批量查询；可空）
     * @param tagWeights    画像标签权重（可空）
     * @return 按 similarity 降序的候选（无画像信号时 similarity 全 0）
     */
    public List<ScoredCourse> behavior(List<RecommendCourse> candidates,
                                       List<RecommendCourse> recentCourses,
                                       Map<String, Integer> tagWeights) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<RecommendCourse> recents = recentCourses == null ? List.of() : recentCourses;
        Map<String, Integer> weights = tagWeights == null ? Map.of() : tagWeights;
        Set<String> recentTags = new LinkedHashSet<>();
        Set<String> recentCategories = new LinkedHashSet<>();
        for (RecommendCourse recent : recents) {
            recentTags.addAll(normalizeTags(recent.tags()));
            String category = normalizeText(recent.category());
            if (!category.isEmpty()) {
                recentCategories.add(category);
            }
        }
        for (String tag : weights.keySet()) {
            String normalized = normalizeText(tag);
            if (!normalized.isEmpty()) {
                recentTags.add(normalized);
            }
        }
        int totalWeight = weights.values().stream().filter(value -> value != null && value > 0)
                .mapToInt(Integer::intValue).sum();
        int denominator = Math.max(1, totalWeight);

        List<ScoredCourse> scored = new ArrayList<>(candidates.size());
        for (RecommendCourse candidate : candidates) {
            Set<String> courseTags = normalizeTags(candidate.tags());
            double tagOverlap = jaccard(courseTags, recentTags);
            String category = normalizeText(candidate.category());
            double categoryMatch = !category.isEmpty() && recentCategories.contains(category) ? 1.0d : 0.0d;
            int matchedWeight = 0;
            for (String tag : courseTags) {
                Integer weight = weights.get(tag);
                if (weight != null && weight > 0) {
                    matchedWeight += weight;
                }
            }
            double tagWeightNorm = Math.min(1.0d, matchedWeight / (double) denominator);
            double similarity = W_SIM_TAG * tagOverlap + W_SIM_CATEGORY * categoryMatch
                    + W_SIM_WEIGHT * tagWeightNorm;
            scored.add(new ScoredCourse(candidate, similarity, similarity, tagOverlap, categoryMatch,
                    tagWeightNorm, ReasonType.SIMILAR_COURSE,
                    behaviorReason(candidate, courseTags, recents, tagWeightNorm)));
        }
        scored.sort(similarityComparator());
        return scored;
    }

    // ------------------------------------------------------------------ 公式

    /** min-max 归一（同批候选内；全相同 → 0，避免除零）。 */
    static double normalizeHot(int studentCount, int minCount, int maxCount) {
        if (maxCount <= minCount) {
            return 0.0d;
        }
        return (studentCount - minCount) / (double) (maxCount - minCount);
    }

    /** 集合交并比：|A∩B| / max(1, |A∪B|)。 */
    static double jaccard(Set<String> left, Set<String> right) {
        if (left.isEmpty() && right.isEmpty()) {
            return 0.0d;
        }
        Set<String> union = new LinkedHashSet<>(left);
        union.addAll(right);
        Set<String> intersection = intersection(left, right);
        return intersection.size() / (double) Math.max(1, union.size());
    }

    static boolean majorsMatch(String userMajor, String courseMajor) {
        String left = normalizeText(userMajor);
        String right = normalizeText(courseMajor);
        return !left.isEmpty() && left.equals(right);
    }

    // ------------------------------------------------------------------ 理由

    private static String coldReason(double tagScore, double majorScore, Set<String> matchedTags, String major) {
        if (tagScore > 0 && !matchedTags.isEmpty()) {
            List<String> labels = matchedTags.stream().limit(REASON_TAG_LIMIT).toList();
            return "与你关注的标签「" + String.join("、", labels) + "」匹配";
        }
        if (majorScore > 0) {
            return "同专业热门课程（" + major.trim() + "）";
        }
        return "热门课程";
    }

    private static String behaviorReason(RecommendCourse candidate, Set<String> courseTags,
                                         List<RecommendCourse> recents, double tagWeightNorm) {
        RecommendCourse bestRecent = null;
        double bestOverlap = 0.0d;
        for (RecommendCourse recent : recents) {
            Set<String> recentTags = normalizeTags(recent.tags());
            Set<String> union = new LinkedHashSet<>(courseTags);
            union.addAll(recentTags);
            double overlap = union.isEmpty() ? 0.0d
                    : intersection(courseTags, recentTags).size() / (double) union.size();
            if (overlap > bestOverlap) {
                bestOverlap = overlap;
                bestRecent = recent;
            }
        }
        if (bestRecent != null) {
            return "与你最近学习的《" + bestRecent.title() + "》相似";
        }
        String category = candidate.category();
        if (category != null && !category.isBlank()) {
            return "与你最近学习的课程分类「" + category.trim() + "」相似";
        }
        if (tagWeightNorm > 0) {
            return "匹配你的学习兴趣标签";
        }
        return "为你推荐";
    }

    // ------------------------------------------------------------------ 排序/工具

    private static Comparator<ScoredCourse> scoreComparator() {
        return Comparator.comparingDouble(ScoredCourse::score).reversed()
                .thenComparing(Comparator.comparingInt((ScoredCourse scored) -> scored.course().studentCount())
                        .reversed())
                .thenComparingLong(scored -> scored.course().courseId());
    }

    private static Comparator<ScoredCourse> similarityComparator() {
        return Comparator.comparingDouble(ScoredCourse::similarity).reversed()
                .thenComparing(Comparator.comparingInt((ScoredCourse scored) -> scored.course().studentCount())
                        .reversed())
                .thenComparingLong(scored -> scored.course().courseId());
    }

    private static Set<String> intersection(Set<String> left, Set<String> right) {
        Set<String> intersection = new LinkedHashSet<>();
        for (String value : left) {
            if (right.contains(value)) {
                intersection.add(value);
            }
        }
        return intersection;
    }

    static Set<String> normalizeTags(List<String> tags) {
        Set<String> normalized = new LinkedHashSet<>();
        if (tags == null) {
            return normalized;
        }
        for (String tag : tags) {
            String value = normalizeText(tag);
            if (!value.isEmpty()) {
                normalized.add(value);
            }
        }
        return normalized;
    }

    private static String normalizeText(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 打分明细（供组合排序/响应组装；分数字段均未四舍五入，响应层保留 2 位小数）。
     *
     * @param course      候选
     * @param score       最终规则分（冷启动 score / 行为 similarity）
     * @param similarity  行为相似度（冷启动为 0）
     * @param tagScore    冷启动标签分 或 行为标签重叠
     * @param majorScore  冷启动专业分 或 行为分类匹配
     * @param hotScore    冷启动热门归一 或 行为标签权重归一
     * @param reasonType  理由类型（M3 只用 RULE_TAG/RULE_HOT/SIMILAR_COURSE）
     * @param reason      理由文案
     */
    public record ScoredCourse(
            RecommendCourse course,
            double score,
            double similarity,
            double tagScore,
            double majorScore,
            double hotScore,
            ReasonType reasonType,
            String reason) {
    }
}
