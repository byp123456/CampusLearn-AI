package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 文档入库命令（{@code POST /internal/v1/rag/ingest} 请求体，{@code Implements.md} §11.4）。
 *
 * <p>{@code traceId} 由 {@code InternalAiClientImpl} 统一注入，调用方不手填；
 * 可选项为 null 时不序列化（契约"只传已知字段"）。
 *
 * @param documentId  业务侧课程文档 ID（&gt;0）
 * @param fileId      业务侧文件 ID（&gt;0）
 * @param courseId    课程 ID（&gt;0，检索过滤维度）
 * @param title       文档标题（1–255）
 * @param sourceUrl   OSS HTTPS 公开直链
 * @param contentHash sha256 裸 64 位小写 hex，幂等键
 * @param fileType    PDF/MARKDOWN/DOCX/PPTX/TXT
 * @param chunkStrategy 切分参数（可选，服务端默认 800/100）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagIngestCommand(
        long documentId,
        long fileId,
        long courseId,
        String title,
        String sourceUrl,
        String contentHash,
        String fileType,
        ChunkStrategy chunkStrategy) {

    /**
     * 切分策略：size 100–2000 默认 800；overlap 0–500 且 &lt; size 默认 100。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChunkStrategy(Integer size, Integer overlap) {
    }
}
