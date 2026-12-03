package com.campuslearn.ai.rag.manage.api.dto;

/**
 * 内部文档删除响应 {@code data}（{@code Implements.md} v1.4 §11.7.1）。
 *
 * @param documentId 业务侧课程文档 ID
 * @param deleted    固定 {@code true}（幂等：重复删除/不存在同样返回 true）
 * @param deletedAt  ISO-8601 软删时间（重复删除回显首次软删时间）
 */
public record RagDocumentDeleteResponse(long documentId, boolean deleted, String deletedAt) {
}
