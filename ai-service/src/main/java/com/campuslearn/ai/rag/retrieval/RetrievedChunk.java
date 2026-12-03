package com.campuslearn.ai.rag.retrieval;

/**
 * 检索命中的 chunk（内部领域模型；citations/检索调试响应由各自 DTO 映射）。
 *
 * @param chunkId    {@code rag_chunks.id}
 * @param documentId 业务侧课程文档 ID（{@code rag_documents.document_id}）
 * @param courseId   课程 ID（检索过滤维度）
 * @param title      文档标题
 * @param chunkNo    文档内 chunk 序号（从 0 起）
 * @param content    chunk 原文
 * @param similarity 余弦相似度原始值（未舍入；响应层统一保留 4 位小数）
 */
public record RetrievedChunk(
        long chunkId,
        long documentId,
        long courseId,
        String title,
        int chunkNo,
        String content,
        double similarity) {
}
