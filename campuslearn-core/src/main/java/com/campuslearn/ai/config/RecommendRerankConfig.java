package com.campuslearn.ai.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 业务侧推荐 LLM 重排装配（M3 T3.6 / D-M3-04；G5 MAJ-01/02 修复轮）。
 *
 * <p>与答疑熔断（{@link AiChatResilienceConfig}）<b>完全独立</b>：
 * <ul>
 *   <li>独立手动 {@link CircuitBreaker} 实例名 {@value #CIRCUIT_BREAKER_NAME}，
 *       失败率 50%/窗口 20/open 30s，<b>并配置慢调用阈值 3000ms/占比 50%</b>
 *       （{@code app.ai.recommend.circuit-breaker.*} 可配）：默认与异步预算对齐、高于真实重排
 *       P95（G5 修复轮实测 1852–2248ms），正常延迟不计慢调用；超时/异常仍在预算处计失败，
 *       慢调用只兜住 &gt;3s 的异常慢响应（G5 r2 NEW-MAJ-01 校准，避免 CB 稳态 OPEN 冻结解释缓存）；</li>
 *   <li><b>主响应不等 AI</b>：重排改为后台异步任务（{@code recommendRerankExecutor} 有界线程池，
 *       满则拒绝并 warn，绝不回压主响应）；异步任务内部再用
 *       {@code recommendRerankCallExecutor}（虚拟线程）承载远程调用，
 *       配合 {@code CompletableFuture.get(async-budget-ms)} 实现后台预算，超时计入 CB 失败；</li>
 *   <li>不使用 {@code synchronized} 包裹阻塞调用（RED-07），虚拟线程下不 pin 载体线程；</li>
 *   <li>不重试：AI 重排是可选增强，失败/超时/熔断一律保留规则结果。</li>
 * </ul>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RecommendRerankProperties.class)
public class RecommendRerankConfig {

    /** 契约口径：推荐重排独立熔断实例名（与 {@code aiServiceChat} 互不影响）。 */
    public static final String CIRCUIT_BREAKER_NAME = "aiServiceRecommend";

    /** 异步重排任务执行器 Bean 名（有界；超载拒绝并 warn）。 */
    public static final String EXECUTOR_NAME = "recommendRerankExecutor";

    /** 远程调用执行器 Bean 名（虚拟线程；承载可被后台预算等待的 HTTP 调用）。 */
    public static final String CALL_EXECUTOR_NAME = "recommendRerankCallExecutor";

    @Bean(name = CIRCUIT_BREAKER_NAME)
    public CircuitBreaker aiServiceRecommendCircuitBreaker(RecommendRerankProperties properties) {
        RecommendRerankProperties.CircuitBreakerDefault config = properties.circuitBreaker();
        CircuitBreakerConfig circuitBreakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(config.slidingWindowSize())
                .minimumNumberOfCalls(config.minimumNumberOfCalls())
                .failureRateThreshold(config.failureRateThreshold())
                .slowCallRateThreshold(config.slowCallRateThreshold())
                .slowCallDurationThreshold(Duration.ofMillis(config.slowCallDurationMs()))
                .waitDurationInOpenState(Duration.ofSeconds(config.openStateSeconds()))
                .permittedNumberOfCallsInHalfOpenState(config.permittedCallsInHalfOpenState())
                .build();
        CircuitBreaker circuitBreaker = CircuitBreaker.of(CIRCUIT_BREAKER_NAME, circuitBreakerConfig);
        log.info("推荐重排熔断器装配完成 name={} failureRate={}% window={} minCalls={} "
                        + "slowCall={}ms/{}% openState={}s asyncBudgetMs={} cacheTtl={}s",
                circuitBreaker.getName(),
                circuitBreakerConfig.getFailureRateThreshold(),
                circuitBreakerConfig.getSlidingWindowSize(),
                circuitBreakerConfig.getMinimumNumberOfCalls(),
                circuitBreakerConfig.getSlowCallDurationThreshold().toMillis(),
                circuitBreakerConfig.getSlowCallRateThreshold(),
                config.openStateSeconds(),
                properties.asyncBudgetMs(),
                properties.explainCacheTtlSeconds());
        return circuitBreaker;
    }

    /**
     * 异步重排任务执行器：<b>有界</b>线程池（线程数/队列容量可配），仅承载“后台重排 + 写缓存”任务；
     * 队列/线程满时由拒绝策略丢弃并 warn（返回规则结果，不影响主响应）。
     */
    @Bean(name = EXECUTOR_NAME, destroyMethod = "shutdown")
    public ExecutorService recommendRerankExecutor(RecommendRerankProperties properties) {
        RecommendRerankProperties.AsyncExecutor config = properties.asyncExecutor();
        AtomicLong sequence = new AtomicLong();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                config.poolSize(), config.poolSize(),
                60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(config.queueCapacity()),
                runnable -> {
                    Thread thread = new Thread(runnable,
                            "recommend-rerank-" + sequence.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                (runnable, pool) -> {
                    log.warn("推荐重排异步任务被拒绝（队列/线程已满），本次解释放弃 activeCount={} queueSize={}",
                            pool.getActiveCount(), pool.getQueue().size());
                    throw new RejectedExecutionException("recommend rerank executor saturated");
                });
        executor.allowCoreThreadTimeOut(true);
        log.info("推荐重排异步执行器装配完成 poolSize={} queueCapacity={}",
                config.poolSize(), config.queueCapacity());
        return executor;
    }

    /**
     * 远程调用执行器：虚拟线程（Java 21），由异步任务在后台等待 {@code async-budget-ms}；
     * 超时后 CB 记录失败，任务返回规则结果（主响应早已返回，不受影响）。
     */
    @Bean(name = CALL_EXECUTOR_NAME, destroyMethod = "close")
    public ExecutorService recommendRerankCallExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
