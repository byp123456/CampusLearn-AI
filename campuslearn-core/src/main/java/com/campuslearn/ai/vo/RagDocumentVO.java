package com.campuslearn.ai.vo;

/**
 * 公网 RAG 文档列表项（{@code Implements.md} v1.4 §8.3：业务库课程文档元数据为准）。
 *
 * @param documentId   业务文档 ID
 * @param courseId     课程 ID
 * @param title        文档标题
 * @param fileType     文件类型（PDF/MARKDOWN/DOCX/PPTX/TXT；M1.6 存量文档按扩展名推导，未知为 null）
 * @param freePreview  是否免费试看（M1.6 语义）
 * @param status       RAG 状态（NOT_INGESTED/PENDING/PROCESSING/SUCCESS/FAILED/DELETED；软删文档不返回）
 * @param ingestTaskId 最近一次入库任务 ID（可空）
 * @param contentHash  内容 sha256（可空，M1.6 存量文档）
 * @param url          文件公开直链
 * @param createdAt    创建时间（ISO-8601）
 * @param updatedAt    更新时间（ISO-8601）
 */
public record RagDocumentVO(
        long documentId,
        long courseId,
        String title,
        String fileType,
        Boolean freePreview,
        String status,
        String ingestTaskId,
        String contentHash,
        String url,
        String createdAt,
        String updatedAt) {
}
