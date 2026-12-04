package com.campuslearn.recommend.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseRecommendApi;
import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.learning.api.LearningAccessApi;
import com.campuslearn.learning.api.LearningProfileApi;
import com.campuslearn.learning.api.LearningProfileApi.LearningProfileSnapshot;
import com.campuslearn.recommend.config.RecommendProperties;
import com.campuslearn.recommend.dto.RecommendQuery;
import com.campuslearn.recommend.enums.ReasonType;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import com.campuslearn.recommend.vo.RecommendItemVO;
import com.campuslearn.recommend.vo.RecommendResponseVO;
import com.campuslearn.user.api.UserProfileApi;
import com.campuslearn.user.api.UserProfileApi.UserProfileSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 推荐读路径编排单测（M3 T3.4 / AC-M3-01~03；G5 MAJ-01 修复轮：解释异步 + 缓存命中）。
 *
 * <p>用 Mockito 隔离跨模块 API、解释缓存与异步任务；真实 {@link RecommendScorer} 锁定打分口径。
 * 覆盖：冷启动/行为相似/冷启动补位、排除已开通与当前课程、limit 收敛、参数校验、
 * 候选为空不 5xx、<b>缓存命中应用重排+解释、缓存 miss 立即返回规则结果并提交异步重排、
 * 非法缓存按 miss 处理</b>。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RecommendServiceImplTest {

    private static final long USER_ID = 10001L;
    private static final String CACHE_KEY = "recommend:explain:10001:HOME:0:digest";

    @Mock
    private LearningAccessApi learningAccessApi;
    @Mock
    private LearningProfileApi learningProfileApi;
    @Mock
    private UserProfileApi userProfileApi;
    @Mock
    private CourseRecommendApi courseRecommendApi;
    @Mock
    private RecommendExplainCache explainCache;
    @Mock
    private RecommendExplainAsyncService explainAsyncService;

    private RecommendServiceImpl service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new UserPrincipal(USER_ID, Role.STUDENT), null, List.of()));
        service = new RecommendServiceImpl(properties(), learningAccessApi, learningProfileApi, userProfileApi,
                courseRecommendApi, new RecommendScorer(), explainCache, explainAsyncService);
        when(learningAccessApi.accessibleCourseIds(anyLong(), anyInt())).thenReturn(List.of());
        when(learningProfileApi.profileOf(USER_ID)).thenReturn(emptyProfile());
        when(userProfileApi.profileOf(USER_ID)).thenReturn(Optional.of(
                new UserProfileSnapshot(USER_ID, "软件工程", List.of("java"))));
        when(explainCache.key(anyLong(), any(), any(), anyList())).thenReturn(CACHE_KEY);
        when(explainCache.get(CACHE_KEY)).thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ------------------------------------------------------------------ 冷启动

    @Test
    @DisplayName("冷启动 HOME：标签命中优先；排除已开通课程；解释未就绪 explainAvailable=false/fallback=false")
    void coldStart_home_tagMatchAndExcludeAccessible() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "Java 课", 10, "backend", "软件工程", "java"),
                course(2L, "Python 课", 100, "backend", "软件工程", "python")));
        when(learningAccessApi.accessibleCourseIds(USER_ID, 200)).thenReturn(List.of(99L));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.items()).hasSize(2);
        RecommendItemVO first = response.items().get(0);
        assertThat(first.courseId()).isEqualTo(1L);
        assertThat(first.reasonType()).isEqualTo(ReasonType.RULE_TAG);
        assertThat(first.score()).isBetween(java.math.BigDecimal.ZERO, java.math.BigDecimal.ONE);
        assertThat(response.explainAvailable()).isFalse();
        assertThat(response.explainText()).isNull();
        assertThat(response.fallback()).isFalse();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<Long>> excludeCaptor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(courseRecommendApi).onShelfCandidates(excludeCaptor.capture(), eq(15));
        assertThat(excludeCaptor.getValue()).contains(99L);
        verify(explainAsyncService).schedule(eq(RecommendScene.HOME), eq(USER_ID), eq(CACHE_KEY), anyList());
    }

    @Test
    @DisplayName("COURSE_DETAIL：当前课程加入排除集合，并由 Scene 传入解释缓存/异步重排")
    void courseDetail_excludesCurrentCourse() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "相关课", 10, "backend", "软件工程", "java")));

        RecommendResponseVO response = service.recommend(
                new RecommendQuery(RecommendScene.COURSE_DETAIL, 20001L, 5));

        assertThat(response.items()).hasSize(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Collection<Long>> excludeCaptor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(courseRecommendApi).onShelfCandidates(excludeCaptor.capture(), eq(15));
        assertThat(excludeCaptor.getValue()).contains(20001L);
        verify(explainCache).key(eq(USER_ID), eq(RecommendScene.COURSE_DETAIL), eq(20001L), anyList());
        verify(explainAsyncService).schedule(eq(RecommendScene.COURSE_DETAIL), eq(USER_ID),
                eq(CACHE_KEY), anyList());
    }

    // ------------------------------------------------------------------ 行为相似

    @Test
    @DisplayName("有画像的 LEARNING：按行为相似排序 + SIMILAR_COURSE；一次批量查询最近课程快照")
    void learning_withProfile_usesBehaviorSimilarity() {
        when(learningProfileApi.profileOf(USER_ID)).thenReturn(profile(
                List.of(100L), Map.of("java", 3)));
        when(courseRecommendApi.courseSnapshots(anyCollection())).thenReturn(Map.of(
                100L, course(100L, "最近 Java 课", 0, "backend", "软件工程", "java")));
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(2L, "Python 课", 100, "backend", "软件工程", "python"),
                course(1L, "Java 课", 10, "backend", "软件工程", "java")));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.LEARNING, null, 5));

        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).courseId()).isEqualTo(1L);
        assertThat(response.items().get(0).reasonType()).isEqualTo(ReasonType.SIMILAR_COURSE);
        verify(courseRecommendApi).courseSnapshots(anyCollection());
    }

    @Test
    @DisplayName("行为相似不足 limit：用冷启动分数补位（补位项理由保持 RULE_TAG/RULE_HOT）")
    void behavior_insufficientSimilarity_fillsWithColdStart() {
        when(learningProfileApi.profileOf(USER_ID)).thenReturn(profile(List.of(100L), Map.of("java", 3)));
        when(courseRecommendApi.courseSnapshots(anyCollection())).thenReturn(Map.of(
                100L, course(100L, "最近 Java 课", 0, "backend", "软件工程", "java")));
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "相似课", 10, "backend", "软件工程", "java"),
                course(2L, "补位课A", 20, "other", "数学", "python"),
                course(3L, "补位课B", 30, "other", "数学", "rust")));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.LEARNING, null, 3));

        assertThat(response.items()).hasSize(3);
        assertThat(response.items().get(0).courseId()).isEqualTo(1L);
        assertThat(response.items().get(0).reasonType()).isEqualTo(ReasonType.SIMILAR_COURSE);
        assertThat(response.items().subList(1, 3))
                .allSatisfy(item -> assertThat(item.reasonType())
                        .isIn(ReasonType.RULE_TAG, ReasonType.RULE_HOT));
    }

    // ------------------------------------------------------------------ 解释缓存命中/miss

    @Test
    @DisplayName("解释缓存命中：应用缓存 ranking + explainText，explainAvailable=true/fallback=false，不再提交异步")
    void cacheHit_appliesRankingAndExplanation() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "课程1", 10, "backend", "软件工程", "java"),
                course(2L, "课程2", 20, "backend", "软件工程", "java")));
        // 规则顺序：course2（热门高）→ course1；缓存 ranking 反向
        when(explainCache.get(CACHE_KEY)).thenReturn(Optional.of(
                new RecommendExplainCache.CachedExplain(List.of(1L, 2L), "按学习目标排序")));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.items()).extracting(RecommendItemVO::courseId).containsExactly(1L, 2L);
        assertThat(response.explainAvailable()).isTrue();
        assertThat(response.explainText()).isEqualTo("按学习目标排序");
        assertThat(response.fallback()).isFalse();
        verify(explainAsyncService, never()).schedule(any(), anyLong(), any(), anyList());
    }

    @Test
    @DisplayName("缓存 ranking 非法（越界/集合不一致）：按 miss 处理（evict + 提交异步），仍返回规则结果")
    void invalidCachedRankingTreatedAsMiss() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "课程1", 10, "backend", "软件工程", "java"),
                course(2L, "课程2", 20, "backend", "软件工程", "java")));
        when(explainCache.get(CACHE_KEY)).thenReturn(Optional.of(
                new RecommendExplainCache.CachedExplain(List.of(1L, 99L), "非法")));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.explainAvailable()).isFalse();
        assertThat(response.fallback()).isFalse();
        assertThat(response.items()).hasSize(2);
        verify(explainCache).evict(CACHE_KEY);
        verify(explainAsyncService).schedule(eq(RecommendScene.HOME), eq(USER_ID), eq(CACHE_KEY), anyList());
    }

    @Test
    @DisplayName("缓存 miss（含 Redis 不可用 fail-open）：立即返回规则结果 + 提交异步；解释不可用不置 fallback=true")
    void cacheMiss_returnsRulesAndSchedulesAsync() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "课程1", 10, "backend", "软件工程", "java")));

        long startNanos = System.nanoTime();
        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(response.items()).hasSize(1);
        assertThat(response.explainAvailable()).isFalse();
        assertThat(response.fallback()).isFalse();
        assertThat(elapsedMs).as("主响应不得等待 LLM（缓存 miss 也只做规则召回），实际 %dms", elapsedMs)
                .isLessThan(300L);
        verify(explainAsyncService).schedule(eq(RecommendScene.HOME), eq(USER_ID), eq(CACHE_KEY), anyList());
    }

    // ------------------------------------------------------------------ 边界/降级

    @Test
    @DisplayName("无候选：返回空数组 + fallback=true，不提交异步")
    void noCandidates_returnsEmptyWithFallback() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of());

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.items()).isEmpty();
        assertThat(response.fallback()).isTrue();
        assertThat(response.explainAvailable()).isFalse();
        assertThat(response.explainText()).isNull();
        verify(explainAsyncService, never()).schedule(any(), anyLong(), any(), anyList());
    }

    @Test
    @DisplayName("候选查询异常：按空候选降级（不 5xx）")
    void candidateQueryFailure_degradesToEmpty() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt()))
                .thenThrow(new IllegalStateException("db down"));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.items()).isEmpty();
        assertThat(response.fallback()).isTrue();
    }

    @Test
    @DisplayName("已开通课程查询异常：按无已开通处理，仍返回推荐")
    void accessibleQueryFailure_stillRecommends() {
        when(learningAccessApi.accessibleCourseIds(USER_ID, 200)).thenThrow(new IllegalStateException("db down"));
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "Java 课", 10, "backend", "软件工程", "java")));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.items()).hasSize(1);
    }

    @Test
    @DisplayName("画像查询异常：按空画像/无标签回退冷启动，不 5xx")
    void profileQueryFailure_fallsBackToColdStart() {
        when(learningProfileApi.profileOf(USER_ID)).thenThrow(new IllegalStateException("db down"));
        when(userProfileApi.profileOf(USER_ID)).thenThrow(new IllegalStateException("db down"));
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of(
                course(1L, "热门课", 10, "backend", "软件工程")));

        RecommendResponseVO response = service.recommend(new RecommendQuery(RecommendScene.HOME, null, 5));

        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).reasonType()).isEqualTo(ReasonType.RULE_HOT);
    }

    // ------------------------------------------------------------------ 参数校验

    @Test
    @DisplayName("参数校验：COURSE_DETAIL 缺 courseId、limit<1 → 1001")
    void invalidParameters() {
        assertThatThrownBy(() -> service.recommend(new RecommendQuery(RecommendScene.COURSE_DETAIL, null, 5)))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);

        assertThatThrownBy(() -> service.recommend(new RecommendQuery(RecommendScene.HOME, null, 0)))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);

        assertThatThrownBy(() -> service.recommend(new RecommendQuery(null, null, 5)))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("limit>10 收敛为 10（AC-M3-03），候选量按收敛后 limit 计算")
    void limitOverTen_isClamped() {
        when(courseRecommendApi.onShelfCandidates(anyCollection(), anyInt())).thenReturn(List.of());

        service.recommend(new RecommendQuery(RecommendScene.HOME, null, 50));

        verify(courseRecommendApi).onShelfCandidates(anyCollection(), eq(30));
    }

    // ------------------------------------------------------------------ helpers

    private static RecommendProperties properties() {
        return new RecommendProperties(5, 10, 3, 200, 10);
    }

    private static LearningProfileSnapshot emptyProfile() {
        return new LearningProfileSnapshot(USER_ID, List.of(), Map.of(), 0L, 0, null);
    }

    private static LearningProfileSnapshot profile(List<Long> recentCourseIds, Map<String, Integer> tagWeights) {
        return new LearningProfileSnapshot(USER_ID, recentCourseIds, tagWeights, 100L, 1, OffsetDateTime.now());
    }

    private static RecommendCourse course(long id, String title, int studentCount, String category,
                                          String major, String... tags) {
        return new RecommendCourse(id, title, null, 0, category, major, List.of(tags), studentCount);
    }
}
