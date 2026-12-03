package com.campuslearn.ai.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 公网检索调试请求 {@code POST /api/v1/admin/rag/search}（{@code Implements.md} v1.4 §8.5，OPERATOR/ADMIN）。
 *
 * <p>业务侧转发内部 {@code POST /internal/v1/rag/search}（§11.6），{@code onShelfOnly} 内部默认 true。
 *
 * @param courseId 课程 ID（&gt;0，强制课程过滤）
 * @param query    检索文本（1–500）
 * @param topK     Top-K（1–20，默认 5）
 * @param efSearch HNSW ef_search（1–1000，可空=配置默认）
 */
public record RagSearchRequest(
        @NotNull(message = "courseId 必填")
        @Positive(message = "courseId 必须为正整数")
        Long courseId,

        @NotBlank(message = "query 必填")
        @Size(max = 500, message = "query 长度不能超过 500")
        String query,

        @Min(value = 1, message = "topK 必须 ≥1")
        @Max(value = 20, message = "topK 必须 ≤20")
        Integer topK,

        @Min(value = 1, message = "efSearch 必须 ≥1")
        @Max(value = 1000, message = "efSearch 必须 ≤1000")
        Integer efSearch) {
}
