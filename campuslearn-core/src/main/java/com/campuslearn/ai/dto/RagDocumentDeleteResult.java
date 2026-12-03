package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 文档删除结果（{@code DELETE /internal/v1/rag/documents/{documentId}} 响应 {@code data}，
 * {@code Implements.md} §11.7.1）。重复删除仍返回 deleted=true（幂等）。
 *
 * @param documentId 业务侧文档 ID
 * @param deleted    固定 true
 * @param deletedAt  ISO-8601 软删时间
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RagDocumentDeleteResult(long documentId, boolean deleted, String deletedAt) {
}
