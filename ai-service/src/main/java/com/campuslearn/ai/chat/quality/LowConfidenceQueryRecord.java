package com.campuslearn.ai.chat.quality;

import com.campuslearn.ai.fallback.FallbackType;

import java.math.BigDecimal;

/**
 * {@code low_confidence_queries} 质量数据记录（T2.7；Spec §6.5）。
 *
 * @param traceId       全链路 traceId（与响应一致）
 * @param userId        提问用户（内部使用，不直接展示）
 * @param courseId      课程 ID（可空；空表示跨课程/全局答疑）
 * @param queryHash     原问题 sha256 裸 64 位小写 hex
 * @param queryPreview  脱敏/截断 ≤200 字符
 * @param topSimilarity top1 相似度（4 位小数，0–1；检索失败为 0.0000）
 * @param fallbackType  兜底类型（FAQ/NONE）
 */
public record LowConfidenceQueryRecord(
        String traceId,
        Long userId,
        Long courseId,
        String queryHash,
        String queryPreview,
        BigDecimal topSimilarity,
        FallbackType fallbackType) {
}
