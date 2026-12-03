package com.campuslearn.ai.vo;

/**
 * 公网文档入库响应 {@code data}（{@code Implements.md} v1.4 §8.1，HTTP 202）。
 *
 * @param documentId   业务侧课程文档 ID
 * @param ingestTaskId 内部入库任务 ID（≤40）
 * @param status       任务状态 {@code PROCESSING}/{@code SUCCESS}/{@code FAILED}
 */
public record RagIngestVO(long documentId, String ingestTaskId, String status) {
}
