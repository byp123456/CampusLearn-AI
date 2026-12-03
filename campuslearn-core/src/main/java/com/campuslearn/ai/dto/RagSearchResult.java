package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 检索结果（{@code POST /internal/v1/rag/search} 响应 {@code data}，{@code Implements.md} §11.6）。
 *
 * @param chunks Top-K chunk（按 similarity 降序；无命中为空数组）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RagSearchResult(List<RagChunk> chunks) {

    /**
     * 单个 chunk（调试/引用组装用；生产答疑不整段回传前端）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RagChunk(
            long chunkId,
            long documentId,
            long courseId,
            String title,
            int chunkNo,
            String content,
            double similarity) {
    }
}
