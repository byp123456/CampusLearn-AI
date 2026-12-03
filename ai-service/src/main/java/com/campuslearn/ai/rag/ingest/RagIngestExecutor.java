package com.campuslearn.ai.rag.ingest;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * 入库异步执行器：Java 21 虚拟线程（IO 密集型：下载/embedding/DB）。
 *
 * <p>设计要点：
 * <ul>
 *   <li>虚拟线程 per task（{@link Executors#newVirtualThreadPerTaskExecutor()}），不占用平台线程；</li>
 *   <li>{@link Semaphore} 限流 4 并发，避免大量入库同时打爆 DashScope/PG 连接池；</li>
 *   <li>worker 顶层捕获 {@link Throwable} 并记录（禁止静默丢失），ENV 关闭时 shutdownNow；</li>
 *   <li>不在 {@code synchronized} 内执行阻塞 IO（RED-07）。</li>
 * </ul>
 */
@Slf4j
@Component
public class RagIngestExecutor {

    /** 最大并发处理任务数（保护 PG 连接池(10) 与 embedding 外部配额）。 */
    private static final int MAX_CONCURRENCY = 4;

    private final RagIngestProcessor processor;
    private final Semaphore permits = new Semaphore(MAX_CONCURRENCY);
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public RagIngestExecutor(RagIngestProcessor processor) {
        this.processor = processor;
    }

    /** 提交异步执行（调用方须在登记事务提交后调用）。 */
    public void schedule(String taskId) {
        executor.execute(() -> {
            try {
                permits.acquire();
                try {
                    processor.process(taskId);
                } finally {
                    permits.release();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("ingest worker interrupted taskId={}", taskId);
            } catch (Throwable t) {
                log.error("ingest worker crashed taskId={}", taskId, t);
            }
        });
    }

    @PreDestroy
    public void shutdown() {
        log.info("shutting down rag ingest executor");
        executor.shutdownNow();
    }
}
