package com.campuslearn.ai.rag.ingest.embed;

import com.campuslearn.ai.rag.ingest.IngestFailCode;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import com.campuslearn.ai.support.TestEmbeddingModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 embedding 批处理单测（Fake EmbeddingModel，不调用外网）：
 * 批量 ≤10、失败重试 2 次（最多 3 次调用）、重试后成功、维度错误不可重试。
 */
class ChunkEmbeddingServiceTest {

    private TestEmbeddingModel embeddingModel;
    private ChunkEmbeddingService service;

    @BeforeEach
    void setUp() {
        embeddingModel = new TestEmbeddingModel();
        service = new ChunkEmbeddingService(embeddingModel);
    }

    @Test
    @DisplayName("批量上限 10：25 个 chunk → 10/10/5 三批，返回顺序与数量一致")
    void batchesAtMostTen() {
        List<String> chunks = chunkTexts(25);

        List<float[]> embeddings = service.embedAll(chunks);

        assertEquals(25, embeddings.size());
        assertEquals(List.of(10, 10, 5), embeddingModel.batchSizes(), "批量必须 ≤10");
        assertEquals(25, embeddingModel.embeddedTextCount());
        for (float[] embedding : embeddings) {
            assertEquals(1024, embedding.length, "embedding 维度必须 1024");
        }
    }

    @Test
    @DisplayName("空输入：不调用模型，返回空列表")
    void emptyInputSkipsModel() {
        assertTrue(service.embedAll(List.of()).isEmpty());
        assertTrue(service.embedAll(null).isEmpty());
        assertEquals(0, embeddingModel.callCount());
    }

    @Test
    @DisplayName("失败重试 2 次：首次失败、第二次成功 → 共 2 次调用")
    void retriesOnceThenSucceeds() {
        embeddingModel.failNextCalls(1);

        List<float[]> embeddings = service.embedAll(chunkTexts(3));

        assertEquals(3, embeddings.size());
        assertEquals(2, embeddingModel.callCount(), "首次失败 + 重试成功 = 2 次调用");
    }

    @Test
    @DisplayName("重试耗尽：连续失败 → EMBEDDING_FAILED 且 retryable=true，共 3 次调用")
    void failsAfterTwoRetries() {
        embeddingModel.failAlways(true);

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> service.embedAll(chunkTexts(2)));

        assertEquals(IngestFailCode.EMBEDDING_FAILED, exception.failCode());
        assertTrue(exception.retryable(), "embedding 失败应标记可重试");
        assertEquals(ChunkEmbeddingService.MAX_ATTEMPTS, embeddingModel.callCount(),
                "首次 + 重试 2 次 = 最多 3 次调用");
    }

    @Test
    @DisplayName("维度错误：返回 512 维 → EMBEDDING_FAILED 且不可重试")
    void wrongDimensionsNotRetryable() {
        embeddingModel.wrongDimensions(true);

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> service.embedAll(chunkTexts(1)));

        assertEquals(IngestFailCode.EMBEDDING_FAILED, exception.failCode());
        assertFalse(exception.retryable(), "维度/数量配置错误重试无意义");
        assertEquals(1, embeddingModel.callCount(), "维度校验失败不应重试");
    }

    private static List<String> chunkTexts(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> "chunk-" + index + "-CampusLearn RAG embedding fixture")
                .collect(Collectors.toList());
    }
}
