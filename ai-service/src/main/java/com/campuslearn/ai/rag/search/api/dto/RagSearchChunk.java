package com.campuslearn.ai.rag.search.api.dto;

import java.math.BigDecimal;

/**
 * 检索命中 chunk（{@code Implements.md} v1.4 §11.6 chunks[]）。
 *
 * @param chunkId    chunk ID
 * @param documentId 业务侧文档 ID
 * @param courseId   课程 ID
 * @param title      文档标题
 * @param chunkNo    文档内 chunk 序号（从 0 起）
 * @param content    chunk 原文（调试/引用组装用；生产答疑不整段回传前端）
 * @param similarity 余弦相似度（0–1，保留 4 位小数）
 */
public record RagSearchChunk(
        long chunkId,
        long documentId,
        long courseId,
        String title,
        int chunkNo,
        String content,
        BigDecimal similarity) {
}
