package com.campuslearn.ai.rag.ingest.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 切分参数（契约 §11.4）：{@code size} 100–2000 默认 800；{@code overlap} 0–500 且 {@code < size} 默认 100。
 *
 * <p>字段可缺省；{@code overlap < size} 的跨字段校验在 {@code RagIngestService} 解析有效值后执行
 * （缺省值与本次请求显式值组合后再判定），越界统一 1001。
 */
public record ChunkStrategyRequest(
        @Min(value = 100, message = "chunkStrategy.size 最小 100")
        @Max(value = 2000, message = "chunkStrategy.size 最大 2000")
        Integer size,

        @Min(value = 0, message = "chunkStrategy.overlap 最小 0")
        @Max(value = 500, message = "chunkStrategy.overlap 最大 500")
        Integer overlap) {
}
