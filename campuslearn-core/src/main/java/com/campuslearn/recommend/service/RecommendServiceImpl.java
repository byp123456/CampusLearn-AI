package com.campuslearn.recommend.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.course.api.CourseRecommendApi;
import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.learning.api.LearningAccessApi;
import com.campuslearn.learning.api.LearningProfileApi;
import com.campuslearn.learning.api.LearningProfileApi.LearningProfileSnapshot;
import com.campuslearn.recommend.config.RecommendProperties;
import com.campuslearn.recommend.dto.RecommendQuery;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import com.campuslearn.recommend.vo.RecommendItemVO;
import com.campuslearn.recommend.vo.RecommendResponseVO;
import com.campuslearn.user.api.UserProfileApi;
import com.campuslearn.user.api.UserProfileApi.UserProfileSnapshot;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 推荐读路径实现（M3 T3.4 / REC-01~03；G5 MAJ-01 修复轮：LLM 解释异步 + Redis 缓存）。
 *
 * <pre>
 * 1. 取登录用户；校验 scene/courseId/limit（COURSE_DETAIL 必填 courseId；limit 1–10，超限收敛）
 * 2. 排除集合 = 已开通学习课程（LearningAccessApi） ∪ 当前课程（详情场景）
 * 3. 候选 = CourseRecommendApi.onShelfCandidates(exclude, limit*3)（单次批量、on-shelf、硬上限）
 * 4. 画像 = LearningProfileApi.profileOf + UserProfileApi.profileOf（不打印标签原文，仅数量）
 * 5. 打分：画像为空 → 冷启动（0.55 tag + 0.25 major + 0.20 hot）；
 *    有画像/LEARNING → 行为相似（0.5 tagOverlap + 0.3 category + 0.2 tagWeight），
 *    不足 limit 用冷启动分数补位（reasonType 保留 RULE_TAG/RULE_HOT）
 * 6. <b>不等待 LLM</b>：查 Redis 解释缓存 key=userId/scene/courseId/items 摘要
 *    - 命中 → 应用缓存 ranking + explanation，explainAvailable=true、fallback=false；
 *    - 未命中 → 立即返回规则 items（explainAvailable=false、fallback=false），并异步提交一次重排
 *      （有界线程池 + SETNX 防抖 + 独立熔断；成功写缓存供后续请求命中）
 * 7. 有候选时 items 永不为空；无候选返回空数组 + fallback=true（不 5xx）
 * 8. Redis/序列化不可用 → 直接返回规则结果（explainAvailable=false），不报错
 * </pre>
 *
 * <p>日志：traceId/scene/itemCount/explainAvailable/explainCacheHit/fallback/latencyMs/interestTagCount
 * （不落标签原文、不落解释全文）。
 */
@Slf4j
@Service
public class RecommendServiceImpl implements RecommendService {

    private final RecommendProperties properties;
    private final LearningAccessApi learningAccessApi;
    private final LearningProfileApi learningProfileApi;
    private final UserProfileApi userProfileApi;
    private final CourseRecommendApi courseRecommendApi;
    private final RecommendScorer scorer;
    private final RecommendExplainCache explainCache;
    private final RecommendExplainAsyncService explainAsyncService;

    public RecommendServiceImpl(RecommendProperties properties,
                                LearningAccessApi learningAccessApi,
                                LearningProfileApi learningProfileApi,
                                UserProfileApi userProfileApi,
                                CourseRecommendApi courseRecommendApi,
                                RecommendScorer scorer,
                                RecommendExplainCache explainCache,
                                RecommendExplainAsyncService explainAsyncService) {
        this.properties = properties;
        this.learningAccessApi = learningAccessApi;
        this.learningProfileApi = learningProfileApi;
        this.userProfileApi = userProfileApi;
        this.courseRecommendApi = courseRecommendApi;
        this.scorer = scorer;
        this.explainCache = explainCache;
        this.explainAsyncService = explainAsyncService;
    }

    @Override
    public RecommendResponseVO recommend(RecommendQuery query) {
        UserPrincipal user = CurrentUser.get();
        long startNanos = System.nanoTime();
        RecommendScene scene = validate(query);
        int limit = properties.clampLimit(query.limit());
        long userId = user.userId();

        List<Long> accessibleCourseIds = safeAccessibleCourseIds(userId);
        Set<Long> excludeCourseIds = new LinkedHashSet<>(accessibleCourseIds);
        if (query.courseId() != null) {
            excludeCourseIds.add(query.courseId());
        }
        int candidateLimit = Math.min(CourseRecommendApi.MAX_CANDIDATES,
                Math.max(limit * properties.candidateMultiplier(), limit));
        List<RecommendCourse> candidates = safeCandidates(excludeCourseIds, candidateLimit);

        LearningProfileSnapshot learningProfile = safeLearningProfile(userId);
        UserProfileSnapshot userProfile = safeUserProfile(userId);

        List<ScoredCourse> ranked = rank(scene, limit, candidates, learningProfile, userProfile);
        boolean empty = ranked.isEmpty();
        if (empty) {
            log.info("recommend completed traceId={} userId={} scene={} courseId={} limit={} candidateCount={} "
                            + "itemCount=0 explainAvailable=false explainCacheHit=false fallback=true "
                            + "accessibleCount={} interestTagCount={} recentCourseCount={} latencyMs={}",
                    TraceContext.currentTraceId(), userId, scene, query.courseId(), limit, candidates.size(),
                    accessibleCourseIds.size(), userProfile.interestTags().size(),
                    learningProfile.recentCourseIds() == null ? 0 : learningProfile.recentCourseIds().size(),
                    elapsedMillis(startNanos));
            return new RecommendResponseVO(List.of(), null, false, true);
        }

        List<Long> itemCourseIds = ranked.stream().map(item -> item.course().courseId()).toList();
        String cacheKey = explainCache.key(userId, scene, query.courseId(), itemCourseIds);
        Optional<RecommendExplainCache.CachedExplain> cached = explainCache.get(cacheKey);
        List<ScoredCourse> finalOrder = ranked;
        String explainText = null;
        boolean explainAvailable = false;
        boolean cacheHit = false;
        if (cached.isPresent()) {
            Optional<List<ScoredCourse>> reordered = RecommendExplainCache.applyRanking(
                    ranked, cached.get().ranking());
            if (reordered.isPresent()) {
                finalOrder = reordered.get();
                explainText = cached.get().explanation().trim();
                explainAvailable = true;
                cacheHit = true;
            } else {
                // 缓存损坏/候选集合不一致：按 miss 处理并重新异步生成
                explainCache.evict(cacheKey);
            }
        }
        if (!cacheHit) {
            // 缓存 miss：立即返回规则结果，后台异步生成解释供后续请求命中（不阻塞主响应）
            explainAsyncService.schedule(scene, userId, cacheKey, ranked);
        }

        List<RecommendItemVO> items = finalOrder.stream()
                .limit(limit)
                .map(this::toItem)
                .toList();
        log.info("recommend completed traceId={} userId={} scene={} courseId={} limit={} candidateCount={} "
                        + "itemCount={} explainAvailable={} explainCacheHit={} fallback=false accessibleCount={} "
                        + "interestTagCount={} recentCourseCount={} latencyMs={}",
                TraceContext.currentTraceId(), userId, scene, query.courseId(), limit, candidates.size(),
                items.size(), explainAvailable, cacheHit, accessibleCourseIds.size(),
                userProfile.interestTags().size(),
                learningProfile.recentCourseIds() == null ? 0 : learningProfile.recentCourseIds().size(),
                elapsedMillis(startNanos));
        return new RecommendResponseVO(items, explainText, explainAvailable, false);
    }

    // ------------------------------------------------------------------ 校验/回退

    private RecommendScene validate(RecommendQuery query) {
        if (query == null || query.scene() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scene 必填（HOME/COURSE_DETAIL/LEARNING）");
        }
        if (query.limit() < 1) {
            throw new BizException(ErrorCode.PARAM_INVALID, "limit 必须为 1–" + properties.maxLimit());
        }
        if (query.scene() == RecommendScene.COURSE_DETAIL && query.courseId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scene=COURSE_DETAIL 时 courseId 必填");
        }
        if (query.courseId() != null && query.courseId() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        return query.scene();
    }

    /** 权益视图失败不阻断推荐：按“无已开通课程”处理（宁可多推荐，不 5xx）。 */
    private List<Long> safeAccessibleCourseIds(long userId) {
        try {
            List<Long> accessible = learningAccessApi.accessibleCourseIds(userId, properties.maxAccessibleCourses());
            return accessible == null ? List.of() : accessible;
        } catch (RuntimeException ex) {
            log.warn("recommend accessible courses query failed, treat as empty traceId={} error={}",
                    TraceContext.currentTraceId(), ex.getClass().getSimpleName());
            return List.of();
        }
    }

    /** 学习画像查询失败按空画像处理（回退冷启动），不阻断推荐主链路。 */
    private LearningProfileSnapshot safeLearningProfile(long userId) {
        try {
            LearningProfileSnapshot profile = learningProfileApi.profileOf(userId);
            return profile == null
                    ? new LearningProfileSnapshot(userId, List.of(), Map.of(), 0L, 0, null)
                    : profile;
        } catch (RuntimeException ex) {
            log.warn("recommend learning profile query failed, fallback cold start traceId={} error={}",
                    TraceContext.currentTraceId(), ex.getClass().getSimpleName());
            return new LearningProfileSnapshot(userId, List.of(), Map.of(), 0L, 0, null);
        }
    }

    /** 用户画像查询失败按无标签/无专业处理，不阻断推荐主链路。 */
    private UserProfileSnapshot safeUserProfile(long userId) {
        try {
            return userProfileApi.profileOf(userId)
                    .orElse(new UserProfileSnapshot(userId, null, List.of()));
        } catch (RuntimeException ex) {
            log.warn("recommend user profile query failed, treat as no tags traceId={} error={}",
                    TraceContext.currentTraceId(), ex.getClass().getSimpleName());
            return new UserProfileSnapshot(userId, null, List.of());
        }
    }

    /** 候选查询失败按无候选返回（空数组 + fallback=true），不向客户端抛 5xx。 */
    private List<RecommendCourse> safeCandidates(Set<Long> excludeCourseIds, int candidateLimit) {
        try {
            List<RecommendCourse> candidates = courseRecommendApi.onShelfCandidates(excludeCourseIds, candidateLimit);
            return candidates == null ? List.of() : candidates;
        } catch (RuntimeException ex) {
            log.warn("recommend candidate query failed traceId={} error={}",
                    TraceContext.currentTraceId(), ex.getClass().getSimpleName());
            return List.of();
        }
    }

    // ------------------------------------------------------------------ 打分/补位

    /**
     * 规则排序：冷启动 or 行为相似（有画像/LEARNING）+ 冷启动补位。
     *
     * <p>行为相似只取 similarity&gt;0 的项；不足 limit 时按冷启动分数补位，
     * 补位项保留冷启动理由（RULE_TAG/RULE_HOT），避免把“不相似”的课程标成相似。
     */
    List<ScoredCourse> rank(RecommendScene scene, int limit, List<RecommendCourse> candidates,
                            LearningProfileSnapshot learningProfile, UserProfileSnapshot userProfile) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<ScoredCourse> coldStart = scorer.coldStart(candidates, userProfile.major(), userProfile.interestTags());
        if (learningProfile == null) {
            return coldStart.stream().limit(limit).toList();
        }
        boolean behaviorScene = scene == RecommendScene.LEARNING;
        boolean hasProfile = !empty(learningProfile.recentCourseIds()) || !empty(learningProfile.tagWeights());
        if (!behaviorScene && !hasProfile) {
            return coldStart.stream().limit(limit).toList();
        }
        List<RecommendCourse> recentCourses = recentSnapshots(learningProfile);
        List<ScoredCourse> behavior = scorer.behavior(candidates, recentCourses, learningProfile.tagWeights());

        List<ScoredCourse> combined = new ArrayList<>(limit);
        Set<Long> chosen = new HashSet<>();
        for (ScoredCourse item : behavior) {
            if (combined.size() >= limit) {
                break;
            }
            if (item.similarity() > 0 && chosen.add(item.course().courseId())) {
                combined.add(item);
            }
        }
        if (combined.size() < limit) {
            for (ScoredCourse item : coldStart) {
                if (combined.size() >= limit) {
                    break;
                }
                if (chosen.add(item.course().courseId())) {
                    combined.add(item);
                }
            }
        }
        return List.copyOf(combined);
    }

    /** 画像最近学习课程快照（一次批量查询；失败/缺失按空处理，行为分回退冷启动）。 */
    private List<RecommendCourse> recentSnapshots(LearningProfileSnapshot learningProfile) {
        List<Long> recentIds = learningProfile.recentCourseIds();
        if (empty(recentIds)) {
            return List.of();
        }
        List<Long> limited = recentIds.stream()
                .filter(Objects::nonNull)
                .limit(properties.maxRecentCourses())
                .toList();
        try {
            Map<Long, RecommendCourse> snapshots = courseRecommendApi.courseSnapshots(limited);
            if (snapshots == null || snapshots.isEmpty()) {
                return List.of();
            }
            List<RecommendCourse> ordered = new ArrayList<>(limited.size());
            for (Long courseId : limited) {
                RecommendCourse snapshot = snapshots.get(courseId);
                if (snapshot != null) {
                    ordered.add(snapshot);
                }
            }
            return ordered;
        } catch (RuntimeException ex) {
            log.warn("recommend recent course snapshots query failed traceId={} error={}",
                    TraceContext.currentTraceId(), ex.getClass().getSimpleName());
            return List.of();
        }
    }

    // ------------------------------------------------------------------ 响应组装

    private RecommendItemVO toItem(ScoredCourse scored) {
        RecommendCourse course = scored.course();
        return new RecommendItemVO(
                course.courseId(),
                course.title(),
                course.coverUrl(),
                course.priceCent(),
                scored.reason(),
                scored.reasonType(),
                BigDecimal.valueOf(scored.score()).setScale(2, RoundingMode.HALF_UP));
    }

    private static boolean empty(java.util.Collection<?> collection) {
        return collection == null || collection.isEmpty();
    }

    private static boolean empty(Map<?, ?> map) {
        return map == null || map.isEmpty();
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }
}
