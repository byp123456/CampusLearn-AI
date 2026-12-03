package com.campuslearn.ai.rag.ingest.embed;

import com.campuslearn.ai.rag.ingest.IngestFailCode;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * chunk embedding 批处理（T2.4：text-embedding-v3，1024 维；批量 ≤10；失败重试 2 次）。
 *
 * <p>约束：
 * <ul>
 *   <li>每批最多 {@value #BATCH_SIZE} 条（DashScope text-embedding-v3 单次上限）；</li>
 *   <li>单批失败重试 2 次（首次 + 2 次重试 = 最多 3 次调用），固定 100/200ms 短退避，
 *       不引入 Resilience4j 以外的重型重试组件；重试耗尽 → EMBEDDING_FAILED(retryable=true)；</li>
 *   <li>返回值数量/维度必须与输入一致且为 1024 维（与 {@code rag_chunks.embedding vector(1024)} 对齐），
 *       维度/数量不合法属于配置/模型问题，不重试 → EMBEDDING_FAILED(retryable=false)。</li>
 * </ul>
 *
 * <p>测试通过可替换 {@link EmbeddingModel}（Fake 确定性 1024 维）注入，不调用外网。
 */
@Slf4j
@Component
public class ChunkEmbeddingService {

    /** 单批最大条数（DashScope text-embedding-v3 上限 10）。 */
    public static final int BATCH_SIZE = 10;
    /** 首次 + 重试 2 次。 */
    public static final int MAX_ATTEMPTS = 3;
    /** text-embedding-v3 输出维度，与 V1 迁移 vector(1024) 一致。 */
    public static final int EMBEDDING_DIMENSIONS = 1024;

    private final EmbeddingModel embeddingModel;

    public ChunkEmbeddingService(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    /**
     * 对全部 chunk 生成 embedding（按批，顺序与输入一致）。
     *
     * @throws IngestFailureException embedding 失败（EMBEDDING_FAILED）
     */
    public List<float[]> embedAll(List<String> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        List<float[]> embeddings = new ArrayList<>(chunks.size());
        for (int from = 0; from < chunks.size(); from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, chunks.size());
            embeddings.addAll(embedBatch(chunks.subList(from, to)));
        }
        return embeddings;
    }

    private List<float[]> embedBatch(List<String> batch) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                List<float[]> embeddings = embeddingModel.embed(batch);
                validate(batch.size(), embeddings);
                return embeddings;
            } catch (IngestFailureException e) {
                throw e;
            } catch (RuntimeException e) {
                lastError = e;
                log.warn("embedding batch failed attempt={}/{} batchSize={} error={}",
                        attempt, MAX_ATTEMPTS, batch.size(), e.getClass().getSimpleName());
                if (attempt < MAX_ATTEMPTS) {
                    sleepQuietly(attempt * 100L);
                }
            }
        }
        throw new IngestFailureException(IngestFailCode.EMBEDDING_FAILED, true,
                "embedding 失败（已重试 2 次）", lastError);
    }

    private static void validate(int expectedCount, List<float[]> embeddings) {
        if (embeddings == null || embeddings.size() != expectedCount) {
            throw new IngestFailureException(IngestFailCode.EMBEDDING_FAILED, false,
                    "embedding 返回数量与输入不一致");
        }
        for (float[] embedding : embeddings) {
            if (embedding == null || embedding.length != EMBEDDING_DIMENSIONS) {
                throw new IngestFailureException(IngestFailCode.EMBEDDING_FAILED, false,
                        "embedding 维度必须为 " + EMBEDDING_DIMENSIONS);
            }
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestFailureException(IngestFailCode.EMBEDDING_FAILED, true, "embedding 重试被中断", e);
        }
    }
}
