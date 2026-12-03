package com.campuslearn.ai.vo;

/**
 * 公网入库任务状态响应 {@code data}（{@code Implements.md} v1.4 §8.2；字段与内部 §11.5 对齐、失败码已脱敏）。
 *
 * @param taskId     任务 ID
 * @param documentId 业务侧文档 ID
 * @param courseId   课程 ID（可空：业务文档缺失时未知）
 * @param status     {@code PROCESSING}/{@code SUCCESS}/{@code FAILED}
 * @param failCode   失败码（FAILED 时：PARSE_FAILED/EMBEDDING_FAILED/TIMEOUT/STORAGE_FAILED，否则 null）
 * @param retryable  是否可重试
 * @param chunkCount 成功时 chunk 数
 * @param version    文档版本号
 * @param updatedAt  ISO-8601 更新时间
 */
public record RagIngestTaskVO(
        String taskId,
        long documentId,
        Long courseId,
        String status,
        String failCode,
        boolean retryable,
        int chunkCount,
        int version,
        String updatedAt) {
}
