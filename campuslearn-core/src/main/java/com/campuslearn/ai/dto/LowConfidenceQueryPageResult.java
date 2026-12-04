package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;

/**
 * 内部低置信 query 列表响应 {@code data}（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1）。
 *
 * <p>字段与公网 §9.1 对齐：{@code records} 按 {@code id DESC}；{@code topSimilarity} 0–1 保留 4 位小数；
 * {@code queryPreview} 为脱敏/截断值（≤200），不含原始 query 明文。
 *
 * @param records    低置信记录（无记录为空数组）
 * @param page       当前页
 * @param pageSize   每页条数
 * @param total      总条数
 * @param totalPages 总页数
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LowConfidenceQueryPageResult(
        List<Item> records,
        Long page,
        Long pageSize,
        Long total,
        Long totalPages) {

    /**
     * 单条低置信记录（§11.9.1 records[]）。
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
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(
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
}
