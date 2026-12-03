package com.campuslearn.ai.sync;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.common.trace.TraceContext;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * RAG 同步钩子异步执行器（M2 G5 MAJ-03）。
 *
 * <p>修复前：{@code @TransactionalEventListener(AFTER_COMMIT)} 内同步调用 ai-service，课程上下架 /
 * 文档删除接口在 ai-service 慢/挂起时最多阻塞 25s（共享答疑客户端 read 超时），且同步失败仅 warn 无重试。
 *
 * <p>修复后语义（异步尽力，失败可人工重试；不引入 outbox）：
 * <ul>
 *   <li>AFTER_COMMIT 监听器只调用 {@link #submitCourseStatus}/{@link #submitDocumentDelete} 提交任务，
 *       立即返回，主接口延迟与 ai-service 无关；</li>
 *   <li>任务在<b>有界</b>线程池执行（{@code app.ai.sync.pool-size/queue-capacity}），队列满时拒绝并 warn，
 *       绝不回压主业务线程；</li>
 *   <li>后台线程把真实远程调用放到虚拟线程执行，并最多等待 {@code app.ai.sync.timeout-ms}：
 *       超时中断调用并 warn（有界超时，不占满线程池）；失败/超时只 warn，不重试、不回传异常；</li>
 *   <li>traceId 从提交线程快照传递到后台线程与虚拟线程，保证业务日志与 ai-service 日志可串联。</li>
 * </ul>
 *
 * <p>红线：本类不在数据库事务内被调用（监听器为 AFTER_COMMIT、删除路径经 AfterCommitRunner），
 * 不在 {@code synchronized} 内做远程调用（AGENTS RED-07）。
 */
@Slf4j
public class RagSyncDispatcher implements AutoCloseable {

    private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

    private final InternalAiClient internalAiClient;
    private final RagSyncProperties properties;
    private final ThreadPoolExecutor executor;

    public RagSyncDispatcher(InternalAiClient internalAiClient, RagSyncProperties properties) {
        this.internalAiClient = Objects.requireNonNull(internalAiClient, "internalAiClient");
        this.properties = Objects.requireNonNull(properties, "properties");
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, "rag-sync-" + THREAD_SEQ.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.executor = new ThreadPoolExecutor(
                properties.poolSize(), properties.poolSize(),
                properties.keepAliveSeconds(), TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(properties.queueCapacity()),
                threadFactory,
                new ThreadPoolExecutor.AbortPolicy());
        this.executor.allowCoreThreadTimeOut(true);
    }

    /**
     * 提交课程上下架同步（{@code POST /internal/v1/rag/course-status}），立即返回。
     *
     * @param traceId 提交线程的 traceId（可空，空则生成）
     */
    public void submitCourseStatus(long courseId, boolean onShelf, String traceId) {
        String trace = normalizeTraceId(traceId);
        submit("course-status", trace, () -> {
            internalAiClient.ragCourseStatus(courseId, onShelf);
            log.info("rag course status synced courseId={} onShelf={} traceId={}",
                    courseId, onShelf, trace);
        });
    }

    /**
     * 提交文档删除同步（{@code DELETE /internal/v1/rag/documents/{documentId}}），立即返回。
     *
     * @param traceId 提交线程的 traceId（可空，空则生成）
     */
    public void submitDocumentDelete(long documentId, String traceId) {
        String trace = normalizeTraceId(traceId);
        submit("document-delete", trace, () -> {
            internalAiClient.deleteRagDocument(documentId);
            log.info("rag document delete synced documentId={} traceId={}", documentId, trace);
        });
    }

    // ------------------------------------------------------------------ internals

    private void submit(String action, String traceId, Runnable remoteCall) {
        if (!properties.enabled()) {
            log.warn("rag sync disabled（app.ai.sync.enabled=false，丢弃一次异步同步）action={} traceId={}",
                    action, traceId);
            return;
        }
        try {
            executor.execute(() -> runWithTimeout(action, traceId, remoteCall));
        } catch (RejectedExecutionException e) {
            // 队列满：异步尽力丢弃，主业务已提交；人工可重试（再次触发同一业务动作或内部接口对账）
            log.warn("rag sync rejected（队列已满，异步尽力丢弃，主业务不受影响）action={} traceId={}",
                    action, traceId);
        }
    }

    /**
     * 后台执行一次远程调用：虚拟线程承载阻塞 IO，后台线程最多等待 {@code timeout-ms}，超时中断。
     */
    private void runWithTimeout(String action, String traceId, Runnable remoteCall) {
        TraceContext.set(traceId);
        FutureTask<Void> task = new FutureTask<>(() -> {
            // 虚拟线程不继承 MDC：显式写入，保证内部客户端取到同一 traceId
            TraceContext.set(traceId);
            remoteCall.run();
            return null;
        });
        Thread worker = Thread.ofVirtual()
                .name("rag-sync-remote-" + THREAD_SEQ.incrementAndGet())
                .start(task);
        try {
            worker.join(properties.timeoutMs());
            if (worker.isAlive()) {
                worker.interrupt();
                log.warn("rag sync timeout（异步尽力，不重试；主业务不受影响）action={} traceId={} timeoutMs={}",
                        action, traceId, properties.timeoutMs());
                return;
            }
            task.get();
        } catch (InterruptedException e) {
            worker.interrupt();
            Thread.currentThread().interrupt();
            log.warn("rag sync interrupted（应用关闭中，异步尽力）action={} traceId={}", action, traceId);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("rag sync failed（异步尽力，不阻塞主业务）action={} traceId={} error={}",
                    action, traceId, cause.getClass().getSimpleName());
        } catch (CancellationException e) {
            log.warn("rag sync cancelled action={} traceId={}", action, traceId);
        } finally {
            TraceContext.clear();
        }
    }

    private static String normalizeTraceId(String traceId) {
        return traceId == null || traceId.isBlank() ? TraceContext.normalizeOrGenerate(null) : traceId;
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(properties.shutdownAwaitMs(), TimeUnit.MILLISECONDS)) {
                log.warn("rag sync executor shutdown timeout（丢弃未完成异步同步）awaitMs={}",
                        properties.shutdownAwaitMs());
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
