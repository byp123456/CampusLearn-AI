package com.campuslearn.ai.rag.ingest;

import java.time.LocalDateTime;

/**
 * {@code ingest_tasks} 行快照（登记/执行/查询共用；Entity 不出 Controller，Controller 只返回 DTO）。
 *
 * @param taskId       入库任务 ID（≤40）
 * @param documentId   业务侧课程文档 ID
 * @param courseId     课程 ID
 * @param fileId       业务侧文件 ID
 * @param fileType     文件类型（PDF/MARKDOWN/DOCX/PPTX/TXT）
 * @param sourceUrl    源文件直链
 * @param title        文档标题
 * @param contentHash  裸 64 位小写 hex（幂等键）
 * @param status       任务状态
 * @param failCode     失败码（非 FAILED 为 null）
 * @param chunkCount   成功时 chunk 数，其余 0
 * @param retryable    FAILED 是否可重试
 * @param version      文档版本号（同 documentId 从 1 递增）
 * @param chunkSize    本次任务切分大小
 * @param chunkOverlap 本次任务切分重叠
 * @param traceId      全链路追踪 ID
 * @param createdAt    创建时间（库会话时区 Asia/Shanghai）
 * @param updatedAt    更新时间
 */
public record IngestTask(
        String taskId,
        long documentId,
        long courseId,
        Long fileId,
        FileType fileType,
        String sourceUrl,
        String title,
        String contentHash,
        IngestStatus status,
        IngestFailCode failCode,
        int chunkCount,
        boolean retryable,
        int version,
        int chunkSize,
        int chunkOverlap,
        String traceId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
