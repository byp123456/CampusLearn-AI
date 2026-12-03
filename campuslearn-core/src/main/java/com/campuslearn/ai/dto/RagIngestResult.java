package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 文档入库结果（{@code POST /internal/v1/rag/ingest} 响应 {@code data}，{@code Implements.md} §11.4）。
 *
 * @param taskId 入库任务 ID（≤40；同 documentId+contentHash 幂等返回原 taskId）
 * @param status {@code PROCESSING}/{@code SUCCESS}/{@code FAILED}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RagIngestResult(String taskId, String status) {
}
