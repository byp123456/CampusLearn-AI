package com.campuslearn.ai.quality;

import com.campuslearn.ai.fallback.FallbackType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code low_confidence_queries} 查询行（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1）。
 *
 * @param id            记录 ID
 * @param traceId       全链路 traceId
 * @param userId        提问用户 ID（可空）
 * @param courseId      课程 ID（可空=全局）
 * @param queryHash     原问题 sha256 裸 64 位小写 hex
 * @param queryPreview  脱敏/截断 ≤200
 * @param topSimilarity top1 相似度（0–1，4 位小数；可空）
 * @param fallbackType  兜底类型
 * @param createdAt     落库时间（timestamp(3)，Asia/Shanghai 会话时区）
 */
record LowConfidenceQueryRow(
        long id,
        String traceId,
        Long userId,
        Long courseId,
        String queryHash,
        String queryPreview,
        BigDecimal topSimilarity,
        FallbackType fallbackType,
        LocalDateTime createdAt) {
}
