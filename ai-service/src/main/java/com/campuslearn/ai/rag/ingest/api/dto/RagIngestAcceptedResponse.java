package com.campuslearn.ai.rag.ingest.api.dto;

/**
 * 入库登记响应（契约 §11.4）：{@code data={taskId,status}}。
 *
 * <p>异步登记成功 HTTP 200（§11 通用约定），首次登记通常 {@code PROCESSING}；
 * 幂等重放返回原任务当前状态（可能为 {@code SUCCESS}/{@code FAILED}）。
 *
 * <p>T2.4 修复轮补充（A→B→A）：同 hash 回放且原版本已被新 hash 取代（SUPERSEDED）时，
 * 登记侧会重新激活该版本（当前 ACTIVE 置 SUPERSEDED、原版本置 ACTIVE），仍返回原 taskId +
 * {@code SUCCESS} 且不重新执行；业务侧可据此把该 documentId 的生效内容切回旧版本。
 *
 * @param taskId 入库任务 ID（≤40）
 * @param status 任务当前状态
 */
public record RagIngestAcceptedResponse(String taskId, String status) {
}
