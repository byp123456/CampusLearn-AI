package com.campuslearn.ai.vo;

/**
 * 公网删除文档响应 {@code data}（{@code Implements.md} v1.4 §8.4：软删 → 内部删向量，T+1min SLO）。
 *
 * @param documentId 业务文档 ID
 * @param deleted    固定 true
 */
public record RagDocumentDeleteVO(long documentId, boolean deleted) {
}
