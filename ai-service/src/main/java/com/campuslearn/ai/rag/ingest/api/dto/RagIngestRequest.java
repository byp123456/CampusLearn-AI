package com.campuslearn.ai.rag.ingest.api.dto;

import com.campuslearn.ai.rag.ingest.FileType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 内部文档入库请求（契约 {@code Implements.md} v1.4 §11.4，逐字段对齐）。
 *
 * <p>{@code contentHash} 为**裸 64 位小写 hex**（sha256 原值，不带 {@code sha256:} 前缀，
 * 与 {@code rag_documents.content_hash CHAR(64)} 同格式）；{@code chunkStrategy} 可缺省，
 * 缺省值取 {@code app.ai.chunk.size/overlap}（800/100）。
 *
 * @param documentId    业务侧课程文档 ID（>0，幂等键之一）
 * @param fileId        业务侧文件 ID（>0）
 * @param courseId      课程 ID（>0，检索过滤维度）
 * @param title         文档标题 1–255
 * @param sourceUrl     OSS 公网直链 ≤1024，仅 http(s)://
 * @param contentHash   64 位小写 hex 内容哈希（幂等键之一）
 * @param fileType      文件类型白名单
 * @param chunkStrategy 切分参数（可缺省）
 * @param traceId       全链路追踪 ID（≤64）
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record RagIngestRequest(
        @NotNull(message = "documentId 必填")
        @Positive(message = "documentId 必须大于 0")
        Long documentId,

        @NotNull(message = "fileId 必填")
        @Positive(message = "fileId 必须大于 0")
        Long fileId,

        @NotNull(message = "courseId 必填")
        @Positive(message = "courseId 必须大于 0")
        Long courseId,

        @NotBlank(message = "title 必填")
        @Size(max = 255, message = "title 长度不能超过 255")
        String title,

        @NotBlank(message = "sourceUrl 必填")
        @Size(max = 1024, message = "sourceUrl 长度不能超过 1024")
        @Pattern(regexp = "^https?://\\S+$", message = "sourceUrl 仅允许 http(s):// 绝对地址")
        String sourceUrl,

        @NotBlank(message = "contentHash 必填")
        @Pattern(regexp = "^[0-9a-f]{64}$", message = "contentHash 必须为 64 位小写 hex")
        String contentHash,

        @NotNull(message = "fileType 必填")
        FileType fileType,

        @Valid
        ChunkStrategyRequest chunkStrategy,

        @NotBlank(message = "traceId 必填")
        @Size(max = 64, message = "traceId 长度不能超过 64")
        String traceId) {
}
