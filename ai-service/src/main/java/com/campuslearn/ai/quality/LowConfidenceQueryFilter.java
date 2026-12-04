package com.campuslearn.ai.quality;

import com.campuslearn.ai.fallback.FallbackType;

import java.time.LocalDateTime;

/**
 * 低置信 query 列表过滤条件（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1）。
 *
 * <p>所有字段可空；非空字段在 SQL 中以 PreparedStatement 绑定（不拼 SQL）。
 *
 * @param courseId     课程过滤（null=不限）
 * @param fallbackType 兜底类型过滤（§6.1 枚举；null=不限）
 * @param from         created_at 下界（含；null=不限）
 * @param to           created_at 上界（含；null=不限）
 */
record LowConfidenceQueryFilter(
        Long courseId,
        FallbackType fallbackType,
        LocalDateTime from,
        LocalDateTime to) {

    /** 指标接口的区间计数过滤（无 courseId/fallbackType 维度）。 */
    static LowConfidenceQueryFilter range(LocalDateTime from, LocalDateTime to) {
        return new LowConfidenceQueryFilter(null, null, from, to);
    }
}
