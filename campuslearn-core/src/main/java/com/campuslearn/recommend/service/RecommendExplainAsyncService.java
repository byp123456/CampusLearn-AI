package com.campuslearn.recommend.service;

import com.campuslearn.ai.config.RecommendRerankConfig;
import com.campuslearn.ai.config.RecommendRerankProperties;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/**
 * 推荐解释异步任务编排（G5 MAJ-01 修复 / D-M3-04 v1.5.2 异步缓存语义）。
 *
 * <p>推荐主响应（{@link RecommendServiceImpl}）在缓存 miss 时调用本类 {@link #schedule}：
 * <ol>
 *   <li><b>防抖</b>：Redis SETNX（TTL {@code dedupe-seconds}）保证同 key 短时重复请求只提交一次 AI 调用；</li>
 *   <li><b>有界异步</b>：任务提交到专用有界线程池（{@code recommendRerankExecutor}），
 *       线程/队列满时丢弃并 warn，<b>绝不阻塞主响应</b>；</li>
 *   <li><b>调用 + 校验</b>：{@link RecommendReranker} 走独立熔断 {@code aiServiceRecommend}
 *       （失败/超时/慢调用均计入 CB），成功且 ranking 合法才写 Redis 缓存；</li>
 *   <li><b>失败不写缓存/不影响主响应</b>：失败/超时/熔断只日志，后续请求仍返回规则结果；
 *       traceId 通过 MDC 透传到后台线程与 ai-service 日志。</li>
 * </ol>
 */
@Slf4j
@Component
public class RecommendExplainAsyncService {

    private final RecommendReranker reranker;
    private final RecommendExplainCache explainCache;
    private final RecommendRerankProperties properties;
    private final ExecutorService executor;

    public RecommendExplainAsyncService(RecommendReranker reranker,
                                        RecommendExplainCache explainCache,
                                        RecommendRerankProperties properties,
                                        @Qualifier(RecommendRerankConfig.EXECUTOR_NAME) ExecutorService executor) {
        this.reranker = reranker;
        this.explainCache = explainCache;
        this.properties = properties;
        this.executor = executor;
    }

    /**
     * 缓存 miss 时提交一次异步重排（不阻塞调用线程；失败只丢解释）。
     *
     * @param scene     推荐场景
     * @param userId    用户 ID
     * @param cacheKey  解释缓存 key（{@link RecommendExplainCache#key}）
     * @param ruleItems 规则结果（将写入缓存的重排候选来源）
     */
    public void schedule(RecommendScene scene, long userId, String cacheKey, List<ScoredCourse> ruleItems) {
        if (ruleItems == null || ruleItems.isEmpty() || !properties.enabled() || cacheKey == null) {
            return;
        }
        if (!explainCache.tryAcquireSubmitLock(cacheKey)) {
            log.debug("recommend explain async skipped: dedupe lock held traceId={} scene={}",
                    TraceContext.currentTraceId(), scene);
            return;
        }
        Map<String, String> parentMdc = MDC.getCopyOfContextMap();
        List<ScoredCourse> items = List.copyOf(ruleItems);
        try {
            executor.execute(() -> runRerankTask(scene, userId, cacheKey, items, parentMdc));
        } catch (RejectedExecutionException e) {
            log.warn("recommend explain async rejected (executor saturated), keep rule result traceId={} scene={}",
                    TraceContext.currentTraceId(), scene);
        }
    }

    private void runRerankTask(RecommendScene scene, long userId, String cacheKey,
                               List<ScoredCourse> items, Map<String, String> parentMdc) {
        applyMdc(parentMdc);
        long startNanos = System.nanoTime();
        try {
            RecommendReranker.RerankOutcome outcome = reranker.rerank(scene, userId, items);
            if (!outcome.explainAvailable() || outcome.explainText() == null
                    || outcome.explainText().isBlank()) {
                log.warn("recommend explain async not cached (fallback) traceId={} scene={} itemCount={} "
                                + "costMs={}", TraceContext.currentTraceId(), scene, items.size(),
                        elapsedMillis(startNanos));
                return;
            }
            if (outcome.items().size() != items.size()) {
                // 候选被截断（maxCandidates < limit）时无法作为完整排序缓存，放弃写入（不影响主响应）
                log.debug("recommend explain async skipped cache: candidate truncated traceId={} scene={}",
                        TraceContext.currentTraceId(), scene);
                return;
            }
            List<Long> ranking = outcome.items().stream()
                    .map(item -> item.course().courseId())
                    .toList();
            boolean written = explainCache.put(cacheKey,
                    new RecommendExplainCache.CachedExplain(ranking, outcome.explainText()));
            log.info("recommend explain async cached traceId={} scene={} itemCount={} written={} costMs={}",
                    TraceContext.currentTraceId(), scene, items.size(), written, elapsedMillis(startNanos));
        } catch (RuntimeException e) {
            // 异步任务任何异常只记录，不影响主响应、不写缓存
            log.warn("recommend explain async failed, keep rule result traceId={} scene={} error={}",
                    TraceContext.currentTraceId(), scene, e.getClass().getSimpleName());
        } finally {
            MDC.clear();
        }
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
}
