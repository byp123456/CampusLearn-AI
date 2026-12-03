package com.campuslearn.ai.sync;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * RAG 事件同步钩子配置（{@code app.ai.sync.*}，M2 G5 MAJ-03）。
 *
 * <p>课程上下架 / 文档删除的事务提交后同步改为<b>异步执行</b>：AFTER_COMMIT 监听器只把任务提交到
 * 本配置描述的有界线程池并立即返回，主接口不再等待 ai-service；后台任务对单次远程调用施加有界超时，
 * 失败/超时/队列满只记录 warn（异步尽力，人工可重试），不回传主业务。
 *
 * <p>默认值面向单实例业务单体（远程调用为短请求，不承载答疑长延迟路径）；可用环境变量覆盖：
 * {@code AI_SYNC_ENABLED / AI_SYNC_POOL_SIZE / AI_SYNC_QUEUE_CAPACITY / AI_SYNC_TIMEOUT_MS /
 * AI_SYNC_KEEP_ALIVE_SECONDS / AI_SYNC_SHUTDOWN_AWAIT_MS}。
 *
 * @param enabled           是否启用异步同步（false=仅记录 warn 后丢弃，便于线上紧急止血）
 * @param poolSize          后台同步线程数（有界，默认 2）
 * @param queueCapacity     等待队列容量（有界，默认 64；满则拒绝并 warn，不阻塞调用方）
 * @param timeoutMs         单次远程调用超时（默认 5000；超时中断调用并 warn，不影响主接口）
 * @param keepAliveSeconds  空闲线程存活秒数（默认 60）
 * @param shutdownAwaitMs   应用关闭时等待在途任务完成的毫秒数（默认 5000）
 */
@ConfigurationProperties(prefix = "app.ai.sync")
public record RagSyncProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("2") int poolSize,
        @DefaultValue("64") int queueCapacity,
        @DefaultValue("5000") int timeoutMs,
        @DefaultValue("60") int keepAliveSeconds,
        @DefaultValue("5000") int shutdownAwaitMs) {

    public static final boolean DEFAULT_ENABLED = true;
    public static final int DEFAULT_POOL_SIZE = 2;
    public static final int DEFAULT_QUEUE_CAPACITY = 64;
    public static final int DEFAULT_TIMEOUT_MS = 5000;
    public static final int DEFAULT_KEEP_ALIVE_SECONDS = 60;
    public static final int DEFAULT_SHUTDOWN_AWAIT_MS = 5000;

    public RagSyncProperties {
        poolSize = poolSize > 0 ? poolSize : DEFAULT_POOL_SIZE;
        queueCapacity = queueCapacity > 0 ? queueCapacity : DEFAULT_QUEUE_CAPACITY;
        timeoutMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
        // ThreadPoolExecutor#allowCoreThreadTimeOut 要求 keep-alive > 0，0/负数回落默认值
        keepAliveSeconds = keepAliveSeconds > 0 ? keepAliveSeconds : DEFAULT_KEEP_ALIVE_SECONDS;
        shutdownAwaitMs = shutdownAwaitMs >= 0 ? shutdownAwaitMs : DEFAULT_SHUTDOWN_AWAIT_MS;
    }
}
