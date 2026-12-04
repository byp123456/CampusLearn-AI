package com.campuslearn.ai.quality.api.dto;

import java.math.BigDecimal;

/**
 * 单条低置信质量数据（{@code Implements.md} v1.5.1 §11.9.1 {@code records[]}，M3 T3.7）。
 *
 * <p>来源 {@code low_confidence_queries}（M2 V1 表）：{@code queryPreview} 为脱敏/截断值，
 * {@code queryHash} 为原问题 sha256 小写 hex（不含明文），不返回原始 query。
 *
 * @param id             记录 ID（BIGSERIAL，列表按 id DESC）
 * @param traceId        全链路 traceId（与答疑响应一致）
 * @param userId         提问用户 ID（内部使用，不直接展示）
 * @param courseId       课程 ID（null=跨课程/全局答疑）
 * @param queryHash      原问题 sha256 裸 64 位小写 hex
 * @param queryPreview   脱敏/截断 ≤200 字符
 * @param topSimilarity  top1 相似度（0–1，4 位小数；检索失败为 0.0000）
 * @param fallbackType   兜底类型（§6.1 枚举 NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY）
 * @param createdAt      ISO-8601 带偏移（Asia/Shanghai）
 */
public record LowConfidenceQueryItem(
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
