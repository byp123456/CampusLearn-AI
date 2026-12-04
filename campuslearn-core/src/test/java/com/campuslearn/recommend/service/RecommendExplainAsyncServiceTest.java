package com.campuslearn.recommend.service;

import com.campuslearn.ai.config.RecommendRerankProperties;
import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.recommend.enums.ReasonType;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 推荐解释异步任务单测（G5 MAJ-01 修复 / D-M3-04 v1.5.2 异步缓存语义）。
 *
 * <p>锁定：缓存 miss 才提交；SETNX 防抖；成功写缓存；失败/降级/截断不写缓存；
 * 执行器拒绝/任务异常不向主响应抛错。
 */
class RecommendExplainAsyncServiceTest {

    private static final long USER_ID = 10001L;
    private static final String CACHE_KEY = "recommend:explain:10001:HOME:0:abc";

    private RecommendReranker reranker;
    private RecommendExplainCache cache;
    private ExecutorService executor;
    private RecommendExplainAsyncService service;

    @BeforeEach
    void setUp() {
        reranker = mock(RecommendReranker.class);
        cache = mock(RecommendExplainCache.class);
        executor = mock(ExecutorService.class);
        service = new RecommendExplainAsyncService(reranker, cache, properties(true), executor);
        when(cache.tryAcquireSubmitLock(CACHE_KEY)).thenReturn(true);
    }

    @Test
    @DisplayName("成功：后台任务写缓存（ranking=重排顺序 + explanation）")
    void schedule_successWritesCache() {
        when(reranker.rerank(eq(RecommendScene.HOME), eq(USER_ID), anyList()))
                .thenReturn(new RecommendReranker.RerankOutcome(items(3L, 1L, 2L), "按学习目标排序", true, false));

        service.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, items(1L, 2L, 3L));

        Runnable task = capturedTask();
        task.run();

        ArgumentCaptor<RecommendExplainCache.CachedExplain> captor =
                ArgumentCaptor.forClass(RecommendExplainCache.CachedExplain.class);
        verify(cache).put(eq(CACHE_KEY), captor.capture());
        assertThat(captor.getValue().ranking()).containsExactly(3L, 1L, 2L);
        assertThat(captor.getValue().explanation()).isEqualTo("按学习目标排序");
    }

    @Test
    @DisplayName("防抖锁已持有/开关关闭/空候选：不提交后台任务")
    void schedule_skipsWhenLockedDisabledOrEmpty() {
        when(cache.tryAcquireSubmitLock(CACHE_KEY)).thenReturn(false);
        service.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, items(1L, 2L));
        verifyNoInteractions(executor);

        RecommendExplainAsyncService disabled = new RecommendExplainAsyncService(
                reranker, cache, properties(false), executor);
        disabled.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, items(1L, 2L));
        disabled.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, List.of());
        verifyNoInteractions(executor);
    }

    @Test
    @DisplayName("LLM 降级/异常/候选截断：不写缓存、不抛出（主响应不受影响）")
    void schedule_fallbackOrFailureDoesNotWriteCache() {
        when(reranker.rerank(any(), eq(USER_ID), anyList()))
                .thenReturn(new RecommendReranker.RerankOutcome(items(1L, 2L), null, false, true));
        assertThatCode(() -> {
            service.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, items(1L, 2L));
            capturedTask().run();
        }).doesNotThrowAnyException();
        verify(cache, never()).put(any(), any());

        when(reranker.rerank(any(), eq(USER_ID), anyList()))
                .thenThrow(new IllegalStateException("ai down"));
        assertThatCode(() -> {
            service.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, items(1L, 2L));
            capturedTask().run();
        }).doesNotThrowAnyException();
        verify(cache, never()).put(any(), any());
    }

    @Test
    @DisplayName("执行器饱和/拒绝：只 warn，不向调用方抛错")
    void schedule_executorRejectsIsSwallowed() {
        org.mockito.Mockito.doThrow(new RejectedExecutionException("saturated"))
                .when(executor).execute(any());

        assertThatCode(() -> service.schedule(RecommendScene.HOME, USER_ID, CACHE_KEY, items(1L, 2L)))
                .doesNotThrowAnyException();
    }

    // ------------------------------------------------------------------ helpers

    private Runnable capturedTask() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        verify(executor, org.mockito.Mockito.atLeastOnce()).execute(captor.capture());
        return captor.getAllValues().get(captor.getAllValues().size() - 1);
    }

    private static RecommendRerankProperties properties(boolean enabled) {
        return new RecommendRerankProperties(enabled, 3000, 10, 300, 10,
                new RecommendRerankProperties.AsyncExecutor(2, 16), null);
    }

    private static List<ScoredCourse> items(Long... courseIds) {
        return java.util.Arrays.stream(courseIds)
                .map(courseId -> {
                    RecommendCourse course = new RecommendCourse(courseId, "课程" + courseId, null, 0,
                            "backend", "软件工程", List.of("java"), 10);
                    return new ScoredCourse(course, 0.9d, 0.0d, 0.0d, 0.0d, 0.0d,
                            ReasonType.RULE_TAG, "reason");
                })
                .toList();
    }
}
