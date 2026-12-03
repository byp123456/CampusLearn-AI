package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 入库任务状态（{@code GET /internal/v1/rag/ingest/{taskId}} 响应 {@code data}，{@code Implements.md} §11.5）。
 *
 * @param taskId     任务 ID
 * @param documentId 业务侧文档 ID
 * @param status     {@code PROCESSING}/{@code SUCCESS}/{@code FAILED}
 * @param failCode   FAILED 时：PARSE_FAILED/EMBEDDING_FAILED/TIMEOUT/STORAGE_FAILED，否则 null
 * @param retryable  FAILED 时是否可重试
 * @param chunkCount SUCCESS 时写入，其余 0
 * @param version    文档版本号（同 documentId 从 1 递增）
 * @param updatedAt  ISO-8601 带偏移
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RagIngestTask(
        String taskId,
        long documentId,
        String status,
        String failCode,
        boolean retryable,
        int chunkCount,
        int version,
        String updatedAt) {
}
