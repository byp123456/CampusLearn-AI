package com.campuslearn.ai.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 公网 RAG 文档入库请求 {@code POST /api/v1/admin/rag/ingest}（{@code Implements.md} v1.4 §8.1）。
 *
 * <p>业务侧校验：课程存在/归属、文件存在且为 {@code COURSE_DOC}、fileType 白名单、contentHash 64 位 hex；
 * 校验通过后事务外调用内部 {@code POST /internal/v1/rag/ingest}（§11.4）。
 *
 * @param courseId      课程 ID（&gt;0，TEACHER 必须为本人课程）
 * @param documentName  文档名（1–255）
 * @param fileUrl       已上传文件 URL（http(s) 绝对地址，≤1024）
 * @param fileType      文件类型白名单 PDF/MARKDOWN/DOCX/PPTX/TXT（§8.1 + M2 Spec §5）
 * @param contentHash   内容 sha256（64 位小写 hex，不带前缀）
 * @param chunkStrategy 切分参数（可选；size 100–2000/overlap 0–500 且 &lt; size）
 */
public record RagIngestRequest(
        @NotNull(message = "courseId 必填")
        @Positive(message = "courseId 必须为正整数")
        Long courseId,

        @NotBlank(message = "documentName 必填")
        @Size(max = 255, message = "documentName 长度不能超过 255")
        String documentName,

        @NotBlank(message = "fileUrl 必填")
        @Size(max = 1024, message = "fileUrl 长度不能超过 1024")
        @Pattern(regexp = "^https?://\\S+$", message = "fileUrl 仅允许 http(s):// 绝对地址")
        String fileUrl,

        @NotBlank(message = "fileType 必填")
        @Pattern(regexp = "^(PDF|MARKDOWN|DOCX|PPTX|TXT)$",
                message = "fileType 仅支持 PDF/MARKDOWN/DOCX/PPTX/TXT")
        String fileType,

        @NotBlank(message = "contentHash 必填")
        @Pattern(regexp = "^[0-9a-f]{64}$", message = "contentHash 必须为 64 位小写 hex")
        String contentHash,

        @Valid
        ChunkStrategy chunkStrategy) {

    /**
     * 切分策略（可选；跨字段 overlap &lt; size 由服务层校验）。
     */
    public record ChunkStrategy(
            @Min(value = 100, message = "chunkStrategy.size 必须 ≥100")
            @Max(value = 2000, message = "chunkStrategy.size 必须 ≤2000")
            Integer size,

            @Min(value = 0, message = "chunkStrategy.overlap 必须 ≥0")
            @Max(value = 500, message = "chunkStrategy.overlap 必须 ≤500")
            Integer overlap) {
    }
}
