package com.campuslearn.ai.rag.search.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 内部检索调试请求（{@code Implements.md} v1.4 §11.6，对应公网 §8.5）。
 *
 * @param courseId   课程 ID（必填 &gt;0，强制课程过滤，禁止跨课程返回）
 * @param query      检索文本（1–500）
 * @param topK       返回条数（1–20，缺省 {@code app.ai.rag.top-k}=5）
 * @param efSearch   HNSW 检索深度（1–1000，缺省 {@code app.ai.rag.ef-search}=40）
 * @param onShelfOnly 是否过滤下架课程（缺省 true，§11.7.2）
 * @param traceId    全链路追踪 ID（必填，同时要求 X-Trace-Id 头）
 */
public record RagSearchRequest(
        @NotNull @Positive Long courseId,
        @NotBlank @Size(min = 1, max = 500) String query,
        @Min(1) @Max(20) Integer topK,
        @Min(1) @Max(1000) Integer efSearch,
        Boolean onShelfOnly,
        @NotBlank @Size(max = 64) String traceId) {
}
