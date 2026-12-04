package com.campuslearn.ai.vo;

import java.math.BigDecimal;

/**
 * 公网低置信 query 列表项（M3 T3.7/T3.8，{@code Implements.md} v1.5.1 §9.1）：
 * 由业务侧转发内部 §11.9.1 结果，字段与内部 records[] 同义（不含原始 query 明文）。
 *
 * @param id            记录 ID
 * @param traceId       全链路 traceId
 * @param userId        提问用户 ID（内部使用，不直接展示）
 * @param courseId      课程 ID（可空）
 * @param queryHash     原问题 sha256 裸 64 位小写 hex
 * @param queryPreview  脱敏/截断 ≤200
 * @param topSimilarity top1 相似度（0–1，4 位小数）
 * @param fallbackType  兜底类型（§6.1 枚举）
 * @param createdAt     ISO-8601 创建时间
 */
public record LowConfidenceQueryVO(
        long id,
        String traceId,
        Long userId,
        Long courseId,
        String queryHash,
        String queryPreview,
        BigDecimal topSimilarity,
        String fallbackType,
        String createdAt) {
}
