package com.campuslearn.course.api;

import java.time.OffsetDateTime;

/**
 * 课程文档的 RAG 管理视图（M2 T2.11，业务库 {@code course_documents} 元数据）。
 *
 * <p>不含软删文档（软删后仅内部同步使用 documentId）；{@code fileType} 对 M1.6 存量文档按文件扩展名推导。
 *
 * @param documentId  业务文档 ID（内部契约 §11.4 documentId）
 * @param courseId    课程 ID
 * @param fileId      文件 ID（{@code files.id}）
 * @param title       文档标题
 * @param url         文件公开直链（OSS）
 * @param fileType    RAG 文件类型（PDF/MARKDOWN/DOCX/PPTX/TXT；存量文档可能为 null）
 * @param contentHash RAG 内容 sha256（64 位小写 hex；存量文档为 null）
 * @param ingestTaskId 最近一次入库任务 ID（可空）
 * @param status      RAG 状态（NOT_INGESTED/PENDING/PROCESSING/SUCCESS/FAILED/DELETED）
 * @param freePreview 是否免费试看（M1.6 语义）
 * @param sortOrder   排序值
 * @param createdAt   创建时间（ISO-8601 带偏移）
 * @param updatedAt   更新时间（ISO-8601 带偏移）
 */
public record RagDocumentView(
        long documentId,
        long courseId,
        long fileId,
        String title,
        String url,
        String fileType,
        String contentHash,
        String ingestTaskId,
        String status,
        boolean freePreview,
        int sortOrder,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
