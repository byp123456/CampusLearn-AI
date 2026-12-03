package com.campuslearn.ai.rag.ingest;

/**
 * 入库执行失败异常：携带 {@link IngestFailCode} 与 {@code retryable} 规则（契约 §11.5）。
 *
 * <p>仅用于异步管道内部（下载/解析/embedding 各阶段），由 {@link RagIngestProcessor} 捕获后
 * 把任务落为 FAILED；{@code message} 必须是可脱敏短文案（禁止 URL 查询串/堆栈/密钥），
 * 会截断后写入 {@code ingest_tasks.error_message}。
 */
public class IngestFailureException extends RuntimeException {

    private final IngestFailCode failCode;
    private final boolean retryable;

    public IngestFailureException(IngestFailCode failCode, boolean retryable, String message) {
        super(message);
        this.failCode = failCode;
        this.retryable = retryable;
    }

    public IngestFailureException(IngestFailCode failCode, boolean retryable, String message, Throwable cause) {
        super(message, cause);
        this.failCode = failCode;
        this.retryable = retryable;
    }

    public IngestFailCode failCode() {
        return failCode;
    }

    public boolean retryable() {
        return retryable;
    }
}
