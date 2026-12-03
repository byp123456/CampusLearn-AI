package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 检索命令（{@code POST /internal/v1/rag/search} 请求体，{@code Implements.md} §11.6）。
 *
 * <p>同步只读；{@code traceId} 由客户端统一注入。可选项为 null 时不序列化（服务端取默认值）。
 *
 * @param courseId    课程 ID（必填，&gt;0，禁止跨课程返回）
 * @param query       查询文本（1–500）
 * @param topK        Top-K（1–20，默认 5）
 * @param efSearch    HNSW ef_search（1–1000，默认 40）
 * @param onShelfOnly 是否只检索上架课程（默认 true）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagSearchCommand(
        long courseId,
        String query,
        Integer topK,
        Integer efSearch,
        Boolean onShelfOnly) {
}
