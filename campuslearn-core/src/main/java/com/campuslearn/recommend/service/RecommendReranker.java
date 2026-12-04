package com.campuslearn.recommend.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.config.RecommendRerankConfig;
import com.campuslearn.ai.config.RecommendRerankProperties;
import com.campuslearn.ai.dto.RecommendRerankCommand;
import com.campuslearn.ai.dto.RecommendRerankResult;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 推荐 LLM 重排调用编排（M3 T3.6 / REC-03 / D-M3-04；G5 MAJ-01/02 修复轮）。
 *
 * <p><b>调用位置变了</b>：本类只在<b>异步任务线程</b>里被
 * {@link RecommendExplainAsyncService} 调用，<b>不再出现在推荐主响应链路</b>；
 * 主响应由 {@link RecommendServiceImpl} 直接返回规则结果（配 Redis 解释缓存）。
 *
 * <p>硬约束（可机械审查）：
 * <ol>
 *   <li><b>后台预算</b>：{@code CompletableFuture.get(async-budget-ms, 剩余后台预算)}，
 *       默认 3000ms（不阻塞主响应）；超时 {@code cancel(true)} 并抛 {@link RerankTimeoutException}，
 *       <b>由熔断器记为失败</b>（G5 MAJ-02：超时/慢调用必须计入 CB）；</li>
 *   <li><b>独立熔断</b>：{@code aiServiceRecommend}（failureRate 50%/窗口 20/open 30s +
 *       <b>慢调用 1200ms/占比 50%</b>），与答疑 {@code aiServiceChat} 互不影响；
 *       熔断打开（{@code CallNotPermittedException}）直接跳过调用；</li>
 *   <li><b>不重试</b>、<b>不删除候选</b>：只按 ranking 调整顺序，未出现在 ranking 的候选追加在末尾；</li>
 *   <li><b>合法性校验</b>：ranking 非空、只含请求候选 courseId、无重复，否则视为失败保留规则顺序；</li>
 *   <li><b>失败只丢解释</b>：{@code fallback=true}/{@code explainAvailable=false}，items 仍非空；
 *       异步任务失败不写缓存、不影响主响应；</li>
 *   <li>traceId 通过 MDC 复制到远程调用线程，保证业务/ai-service 日志可串联（不打印用户标签原文）。</li>
 * </ol>
 */
@Slf4j
@Component
public class RecommendReranker {

    private final InternalAiClient internalAiClient;
    private final CircuitBreaker circuitBreaker;
    private final RecommendRerankProperties properties;
    private final ExecutorService callExecutor;

    public RecommendReranker(InternalAiClient internalAiClient,
                             @Qualifier(RecommendRerankConfig.CIRCUIT_BREAKER_NAME) CircuitBreaker circuitBreaker,
                             RecommendRerankProperties properties,
                             @Qualifier(RecommendRerankConfig.CALL_EXECUTOR_NAME) ExecutorService callExecutor) {
        this.internalAiClient = internalAiClient;
        this.circuitBreaker = circuitBreaker;
        this.properties = properties;
        this.callExecutor = callExecutor;
    }

    /**
     * 对规则候选做可选 LLM 重排（同步阻塞调用，<b>只允许后台异步任务调用</b>）。
     *
     * @param scene     推荐场景
     * @param userId    当前用户 ID
     * @param ruleItems 规则候选（已按规则分排序，非空时取前 maxCandidates）
     * @return 重排结果；失败/超时/熔断/非法输出时返回规则顺序兜底
     */
    public RerankOutcome rerank(RecommendScene scene, long userId, List<ScoredCourse> ruleItems) {
        List<ScoredCourse> safeItems = ruleItems == null ? List.of() : List.copyOf(ruleItems);
        if (safeItems.isEmpty()) {
            return RerankOutcome.fallback(safeItems);
        }
        if (!properties.enabled()) {
            return RerankOutcome.fallback(safeItems);
        }
        int maxCandidates = properties.maxCandidates();
        List<ScoredCourse> candidates = safeItems.size() <= maxCandidates
                ? safeItems : List.copyOf(safeItems.subList(0, maxCandidates));

        RecommendRerankCommand command = new RecommendRerankCommand(
                userId,
                scene.name(),
                candidates.stream()
                        .map(item -> new RecommendRerankCommand.Candidate(
                                item.course().courseId(),
                                item.course().title(),
                                BigDecimal.valueOf(item.score()).setScale(2, RoundingMode.HALF_UP),
                                item.reason()))
                        .toList());

        Map<String, String> parentMdc = MDC.getCopyOfContextMap();
        long callStartNanos = System.nanoTime();
        try {
            RecommendRerankResult result = circuitBreaker.executeSupplier(
                    () -> executeWithBudget(command, parentMdc));
            List<ScoredCourse> reordered = applyRanking(candidates, result);
            if (reordered == null) {
                log.warn("recommend rerank invalid result, keep rule order traceId={} scene={} costMs={} "
                                + "circuitState={}",
                        TraceContext.currentTraceId(), scene, elapsedMillis(callStartNanos),
                        circuitBreaker.getState());
                return RerankOutcome.fallback(safeItems);
            }
            String explanation = result.explanation() == null ? null : result.explanation().trim();
            boolean explainAvailable = explanation != null && !explanation.isBlank();
            log.info("recommend rerank applied traceId={} scene={} candidateCount={} rankingSize={} "
                            + "explainAvailable={} costMs={} circuitState={}",
                    TraceContext.currentTraceId(), scene, candidates.size(), result.ranking().size(),
                    explainAvailable, elapsedMillis(callStartNanos), circuitBreaker.getState());
            return new RerankOutcome(reordered, explainAvailable ? explanation : null, explainAvailable, false);
        } catch (CallNotPermittedException e) {
            log.warn("recommend rerank skipped: circuit open traceId={} scene={} circuitState={}",
                    TraceContext.currentTraceId(), scene, circuitBreaker.getState());
            return RerankOutcome.fallback(safeItems);
        } catch (RerankTimeoutException e) {
            log.warn("recommend rerank timeout, keep rule order traceId={} scene={} asyncBudgetMs={} costMs={} "
                            + "circuitState={}",
                    TraceContext.currentTraceId(), scene, properties.asyncBudgetMs(),
                    elapsedMillis(callStartNanos), circuitBreaker.getState());
            return RerankOutcome.fallback(safeItems);
        } catch (RuntimeException e) {
            log.warn("recommend rerank failed, keep rule order traceId={} scene={} circuitState={} costMs={} error={}",
                    TraceContext.currentTraceId(), scene, circuitBreaker.getState(),
                    elapsedMillis(callStartNanos), e.getClass().getSimpleName());
            return RerankOutcome.fallback(safeItems);
        }
    }

    // ------------------------------------------------------------------ 远程调用（CAS 预算）

    /**
     * 在后台预算内等待远程重排结果；超时抛 {@link RerankTimeoutException}（熔断器据此记录失败）。
     *
     * <p>注：JDK {@code CompletableFuture#cancel} 不会中断已经发起的 HTTP 调用（G5 MAJ-02 残留风险），
     * 但调用已移出主响应链路，且熔断器会在慢调用/超时累计后 open，后续不再发起调用；
     * 在途请求最终受内部 AI 客户端 read timeout 约束。
     */
    private RecommendRerankResult executeWithBudget(RecommendRerankCommand command,
                                                    Map<String, String> parentMdc) {
        CompletableFuture<RecommendRerankResult> future = CompletableFuture.supplyAsync(() -> {
            applyMdc(parentMdc);
            try {
                return internalAiClient.recommendRerank(command);
            } finally {
                MDC.clear();
            }
        }, callExecutor);
        try {
            return future.get(properties.asyncBudgetMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new RerankTimeoutException(properties.asyncBudgetMs());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new RerankInterruptedException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("recommend rerank call failed", cause);
        }
    }

    // ------------------------------------------------------------------ ranking 应用/校验

    /**
     * 应用 ranking：只允许候选内 courseId、无重复、ranking 非空；未命中候选追加在末尾（不删除）。
     *
     * @return 重排后的候选；非法输出返回 null（调用方保留规则顺序）
     */
    static List<ScoredCourse> applyRanking(List<ScoredCourse> candidates, RecommendRerankResult result) {
        if (result == null || result.fallback()) {
            return null;
        }
        List<Long> ranking = result.ranking();
        if (ranking == null || ranking.isEmpty()) {
            return null;
        }
        Map<Long, ScoredCourse> byCourseId = new HashMap<>();
        for (ScoredCourse candidate : candidates) {
            byCourseId.put(candidate.course().courseId(), candidate);
        }
        Set<Long> seen = new HashSet<>();
        List<ScoredCourse> reordered = new ArrayList<>(candidates.size());
        for (Long courseId : ranking) {
            if (courseId == null || !byCourseId.containsKey(courseId) || !seen.add(courseId)) {
                return null;
            }
            reordered.add(byCourseId.get(courseId));
        }
        for (ScoredCourse candidate : candidates) {
            if (!seen.contains(candidate.course().courseId())) {
                reordered.add(candidate);
            }
        }
        return List.copyOf(reordered);
    }

    private static void applyMdc(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    /** 后台重排超时（运行时异常：熔断器按失败记录，且不触发主响应失败）。 */
    static final class RerankTimeoutException extends RuntimeException {

        RerankTimeoutException(int budgetMs) {
            super("recommend rerank exceeded async budget " + budgetMs + "ms");
        }
    }

    /** 后台重排线程被中断。 */
    static final class RerankInterruptedException extends RuntimeException {

        RerankInterruptedException(InterruptedException cause) {
            super("recommend rerank interrupted", cause);
        }
    }

    /**
     * 重排结果：items 为最终顺序（规则顺序或 LLM 顺序），explain 为可选 AI 解释。
     *
     * @param items            最终推荐项（有候选时非空）
     * @param explainText      AI 解释（仅成功且非空时）
     * @param explainAvailable AI 解释是否可用
     * @param fallback         是否降级（LLM 失败/超时/熔断/非法/开关关闭）
     */
    public record RerankOutcome(
            List<ScoredCourse> items,
            String explainText,
            boolean explainAvailable,
            boolean fallback) {

        public RerankOutcome {
            items = items == null ? List.of() : List.copyOf(items);
        }

        static RerankOutcome fallback(List<ScoredCourse> items) {
            return new RerankOutcome(items, null, false, true);
        }
    }
}
