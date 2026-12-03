package com.campuslearn.ai.rag.ingest.api.dto;

import com.campuslearn.ai.common.time.IsoTimes;
import com.campuslearn.ai.rag.ingest.IngestTask;

/**
 * 入库任务状态响应（契约 {@code Implements.md} §11.5）。
 *
 * @param taskId     任务 ID
 * @param documentId 业务侧文档 ID
 * @param status     PROCESSING/SUCCESS/FAILED
 * @param failCode   FAILED 时失败码，其余 null
 * @param retryable  FAILED 时是否可重试；PROCESSING/SUCCESS 恒 false
 * @param chunkCount SUCCESS 时 chunk 数，其余 0
 * @param version    文档版本号（同 documentId 从 1 递增）
 * @param updatedAt  ISO-8601 带偏移（Asia/Shanghai）
 */
public record RagIngestTaskStatusResponse(
        String taskId,
        long documentId,
        String status,
        String failCode,
        boolean retryable,
        int chunkCount,
        int version,
        String updatedAt) {

    public static RagIngestTaskStatusResponse from(IngestTask task) {
        return new RagIngestTaskStatusResponse(
                task.taskId(),
                task.documentId(),
                task.status().name(),
                task.failCode() == null ? null : task.failCode().name(),
                task.retryable(),
                task.chunkCount(),
                task.version(),
                IsoTimes.toIso(task.updatedAt()));
    }
}
