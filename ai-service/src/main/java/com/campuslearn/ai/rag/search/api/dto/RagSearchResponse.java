package com.campuslearn.ai.rag.search.api.dto;

import java.util.List;

/**
 * 内部检索调试响应（{@code Implements.md} v1.4 §11.6）：按 similarity 降序；无命中 {@code chunks=[]}。
 */
public record RagSearchResponse(List<RagSearchChunk> chunks) {
}
