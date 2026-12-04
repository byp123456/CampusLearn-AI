package com.campuslearn.ai.quality.api.dto;

import java.util.List;

/**
 * 低置信 query 分页响应 {@code data}（{@code Implements.md} v1.5.1 §11.9.1，M3 T3.7）。
 *
 * <p>分页约定 §1.5：{@code records/page/pageSize/total/totalPages}；排序稳定
 * （主排序 {@code id DESC}，主键唯一兜底）；{@code queryPreview} 只返回脱敏截断值。
 *
 * @param records    低置信记录（无记录为空数组）
 * @param page       当前页（≥1）
 * @param pageSize   每页条数（1–100）
 * @param total      总条数
 * @param totalPages 总页数（total=0 时为 0）
 */
public record LowConfidenceQueryPageResponse(
        List<LowConfidenceQueryItem> records,
        long page,
        long pageSize,
        long total,
        long totalPages) {
}
