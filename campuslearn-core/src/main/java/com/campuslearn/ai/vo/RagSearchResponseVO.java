package com.campuslearn.ai.vo;

import java.util.List;

/**
 * 公网检索调试响应 {@code data}（{@code Implements.md} v1.4 §8.5：Top-K chunk + 相似度 + 过滤条件回显）。
 *
 * @param courseId    课程 ID（过滤条件回显）
 * @param onShelfOnly 是否只检索上架课程（内部默认 true，回显）
 * @param chunks      Top-K chunk（按 similarity 降序；无命中空数组）
 */
public record RagSearchResponseVO(long courseId, boolean onShelfOnly, List<Chunk> chunks) {

    /**
     * 单个 chunk（调试用；字段与内部 §11.6 对齐）。
     */
    public record Chunk(
            long chunkId,
            long documentId,
            long courseId,
            String title,
            int chunkNo,
            String content,
            double similarity) {
    }
}
