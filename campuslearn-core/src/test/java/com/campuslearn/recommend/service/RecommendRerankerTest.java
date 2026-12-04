package com.campuslearn.recommend.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.config.RecommendRerankProperties;
import com.campuslearn.ai.dto.RecommendRerankCommand;
import com.campuslearn.ai.dto.RecommendRerankResult;
import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.recommend.enums.ReasonType;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 推荐 LLM 重排编排单测（M3 T3.6 / AC-M3-04 / D-M3-04；G5 MAJ-01/02 修复轮）。
 *
 * <p>覆盖：成功重排 + 解释、部分 ranking 不删除候选、非法 ranking（越界/重复/空）保留规则顺序、
 * ai-service 兜底响应、异常/后台预算超时降级、熔断打开降级、开关关闭不调用；
 * <b>并锁定 G5 MAJ-02：慢调用/超时必须计入独立熔断并开闸，open 后不再调用 AI</b>。
 */
class RecommendRerankerTest {

    private static final long USER_ID = 10001L;
    private static final int ASYNC_BUDGET_MS = 500;

    private InternalAiClient internalAiClient;
    private CircuitBreaker circuitBreaker;
    private ExecutorService callExecutor;
    private RecommendReranker reranker;

    @BeforeEach
    void setUp() {
        internalAiClient = mock(InternalAiClient.class);
        circuitBreaker = CircuitBreaker.of("test-recommend", CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(1))
                .slowCallRateThreshold(50.0f)
                .slowCallDurationThreshold(Duration.ofMillis(100))
                .build());
        callExecutor = Executors.newVirtualThreadPerTaskExecutor();
        reranker = new RecommendReranker(internalAiClient, circuitBreaker, properties(true), callExecutor);
    }

    @AfterEach
    void tearDown() {
        callExecutor.close();
    }

    @Test
    @DisplayName("重排成功：按 ranking 调整顺序 + explainText，fallback=false/explainAvailable=true")
    void rerank_success_appliesRankingAndExplanation() {
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(3L, 1L, 2L), "按标签匹配优先", false));

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.fallback()).isFalse();
        assertThat(outcome.explainAvailable()).isTrue();
        assertThat(outcome.explainText()).isEqualTo("按标签匹配优先");
        assertThat(outcome.items()).extracting(item -> item.course().courseId())
                .containsExactly(3L, 1L, 2L);
    }

    @Test
    @DisplayName("部分 ranking：只移动 ranking 内候选，未出现候选追加末尾（不删除候选）")
    void rerank_partialRankingKeepsRemainingCandidates() {
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(2L), null, false));

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.items()).extracting(item -> item.course().courseId())
                .containsExactly(2L, 1L, 3L);
        assertThat(outcome.fallback()).isFalse();
        assertThat(outcome.explainAvailable()).isFalse();
        assertThat(outcome.explainText()).isNull();
    }

    @Test
    @DisplayName("请求体：userId/scene/candidates(courseId/title/score/ruleReason) 与契约一致")
    void rerank_requestBodyMatchesContract() {
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(1L), "ok", false));

        reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        ArgumentCaptor<RecommendRerankCommand> captor = ArgumentCaptor.forClass(RecommendRerankCommand.class);
        verify(internalAiClient).recommendRerank(captor.capture());
        RecommendRerankCommand command = captor.getValue();
        assertThat(command.userId()).isEqualTo(USER_ID);
        assertThat(command.scene()).isEqualTo("HOME");
        assertThat(command.candidates()).hasSize(3);
        assertThat(command.candidates().get(0).courseId()).isEqualTo(1L);
        assertThat(command.candidates().get(0).title()).isEqualTo("课程1");
        assertThat(command.candidates().get(0).score()).isNotNull();
        assertThat(command.candidates().get(0).ruleReason()).isNotBlank();
    }

    @Test
    @DisplayName("非法 ranking：非候选 courseId → 保留规则顺序、fallback=true")
    void rerank_rankingWithUnknownCourseIdFallsBack() {
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(99L, 1L), "非法", false));

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.fallback()).isTrue();
        assertThat(outcome.explainAvailable()).isFalse();
        assertThat(outcome.items()).extracting(item -> item.course().courseId())
                .containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("非法 ranking：重复 courseId / 空 ranking → 保留规则顺序、fallback=true")
    void rerank_duplicateOrEmptyRankingFallsBack() {
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(1L, 1L), "重复", false));
        assertThat(reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems()).fallback()).isTrue();

        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(), "空", false));
        RecommendReranker.RerankOutcome empty = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());
        assertThat(empty.fallback()).isTrue();
        assertThat(empty.items()).hasSize(3);
    }

    @Test
    @DisplayName("ai-service 自身兜底（fallback=true）→ 业务保留规则顺序、fallback=true")
    void rerank_aiFallbackKeepsRuleOrder() {
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(3L, 2L, 1L), null, true));

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.fallback()).isTrue();
        assertThat(outcome.items()).extracting(item -> item.course().courseId())
                .containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("调用异常 → 保留规则顺序、fallback=true，不抛异常（不 5xx）")
    void rerank_exceptionFallsBack() {
        when(internalAiClient.recommendRerank(any())).thenThrow(
                new com.campuslearn.ai.exception.AiServiceException(7002, 503, "trace", "mock"));

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.fallback()).isTrue();
        assertThat(outcome.items()).hasSize(3);
        assertThat(outcome.explainText()).isNull();
    }

    @Test
    @DisplayName("G5 MAJ-02 后台预算超时：≤预算+余量降级，超时计入 CB 失败")
    void rerank_timeoutFallsBackAndCountsCircuitFailure() {
        when(internalAiClient.recommendRerank(any())).thenAnswer(invocation -> {
            Thread.sleep(1_500L);
            return new RecommendRerankResult(List.of(1L), "迟到的解释", false);
        });
        RecommendReranker fastReranker = new RecommendReranker(internalAiClient, circuitBreaker,
                properties(true, 150), callExecutor);

        long startNanos = System.nanoTime();
        RecommendReranker.RerankOutcome outcome = fastReranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertThat(outcome.fallback()).isTrue();
        assertThat(outcome.items()).hasSize(3);
        assertThat(elapsedMs).as("后台预算 150ms，实际 %dms", elapsedMs).isLessThan(1_000L);
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("G5 MAJ-02 慢而成功：慢调用计入 CB，达到阈值后 OPEN，后续不再调用 AI")
    void rerank_slowSuccessfulCallsOpenCircuit() {
        when(internalAiClient.recommendRerank(any())).thenAnswer(invocation -> {
            Thread.sleep(150L);
            return new RecommendRerankResult(List.of(1L), "慢但成功的解释", false);
        });

        // 第 1、2 次：每次 150ms > 慢调用阈值 100ms → 100% 慢调用，minCalls=2 后 OPEN
        assertThat(reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems()).explainAvailable()).isTrue();
        assertThat(circuitBreaker.getMetrics().getNumberOfSlowSuccessfulCalls()).isGreaterThanOrEqualTo(1);
        assertThat(reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems()).explainAvailable()).isTrue();
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // OPEN 后：快速降级且不再调用 ai-service
        RecommendReranker.RerankOutcome openOutcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());
        assertThat(openOutcome.fallback()).isTrue();
        assertThat(openOutcome.items()).hasSize(3);
        verify(internalAiClient, times(2)).recommendRerank(any());
    }

    @Test
    @DisplayName("G5 MAJ-02 超时连续发生：失败率触发 OPEN，open 后跳过 AI 调用")
    void rerank_timeoutsOpenCircuitAndSkipAi() {
        when(internalAiClient.recommendRerank(any())).thenAnswer(invocation -> {
            Thread.sleep(800L);
            return new RecommendRerankResult(List.of(1L), "超时解释", false);
        });
        RecommendReranker fastReranker = new RecommendReranker(internalAiClient, circuitBreaker,
                properties(true, 100), callExecutor);

        assertThat(fastReranker.rerank(RecommendScene.HOME, USER_ID, ruleItems()).fallback()).isTrue();
        assertThat(fastReranker.rerank(RecommendScene.HOME, USER_ID, ruleItems()).fallback()).isTrue();
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isGreaterThanOrEqualTo(2);

        assertThat(fastReranker.rerank(RecommendScene.HOME, USER_ID, ruleItems()).fallback()).isTrue();
        verify(internalAiClient, times(2)).recommendRerank(any());
    }

    @Test
    @DisplayName("熔断打开 → 快速降级，不调用 ai-service，items 非空")
    void rerank_circuitOpenFallsBack() {
        circuitBreaker.transitionToOpenState();
        when(internalAiClient.recommendRerank(any())).thenReturn(
                new RecommendRerankResult(List.of(1L), "不应调用", false));

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.fallback()).isTrue();
        assertThat(outcome.items()).hasSize(3);
        verify(internalAiClient, never()).recommendRerank(any());
    }

    @Test
    @DisplayName("开关关闭 → 不调用 ai-service，直接规则结果兜底")
    void rerank_disabledSkipsAi() {
        reranker = new RecommendReranker(internalAiClient, circuitBreaker, properties(false), callExecutor);

        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, ruleItems());

        assertThat(outcome.fallback()).isTrue();
        assertThat(outcome.items()).hasSize(3);
        verify(internalAiClient, never()).recommendRerank(any());
    }

    @Test
    @DisplayName("空候选 → 空 items 兜底，不调用 ai-service")
    void rerank_emptyCandidates() {
        RecommendReranker.RerankOutcome outcome = reranker.rerank(RecommendScene.HOME, USER_ID, List.of());

        assertThat(outcome.items()).isEmpty();
        assertThat(outcome.fallback()).isTrue();
        verify(internalAiClient, never()).recommendRerank(any());
    }

    // ------------------------------------------------------------------ helpers

    private static List<ScoredCourse> ruleItems() {
        return List.of(
                scored(1L, "课程1", 0.90d),
                scored(2L, "课程2", 0.80d),
                scored(3L, "课程3", 0.70d));
    }

    private static ScoredCourse scored(long courseId, String title, double score) {
        RecommendCourse course = new RecommendCourse(courseId, title, null, 0, "backend", "软件工程",
                List.of("java"), 10);
        return new ScoredCourse(course, score, 0.0d, 0.0d, 0.0d, 0.0d, ReasonType.RULE_TAG, "与你关注的标签匹配");
    }

    private static RecommendRerankProperties properties(boolean enabled) {
        return properties(enabled, ASYNC_BUDGET_MS);
    }

    private static RecommendRerankProperties properties(boolean enabled, int asyncBudgetMs) {
        return new RecommendRerankProperties(
                enabled, asyncBudgetMs, 10, 300, 10,
                new RecommendRerankProperties.AsyncExecutor(2, 16),
                new RecommendRerankProperties.CircuitBreakerDefault(50.0f, 4, 2, 1, 1, 100, 50.0f));
    }
}
