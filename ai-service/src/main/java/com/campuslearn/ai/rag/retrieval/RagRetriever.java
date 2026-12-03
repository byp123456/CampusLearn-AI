package com.campuslearn.ai.rag.retrieval;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.resilience.AiResilience;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * RAG 检索器（T2.5；T2.8 经 embedding 熔断器）：query embedding（text-embedding-v3，1024 维）→ PG pgvector 检索。
 *
 * <p>错误语义（契约 §11.6）：embedding/DB 依赖失败统一 {@code 7003}，由调用方决定降级：
 * <ul>
 *   <li>检索调试接口：直接返回 7003（业务侧按 §8.5 降级）；</li>
 *   <li>答疑编排：捕获后返回 200 兜底（FAQ/NONE），不向前抛 7003（T2.6 要求“尽量兜底”）。</li>
 * </ul>
 *
 * <p>闭环要求：embedding 在事务外先执行（远程 IO 不入事务，AGENTS §5.1），且经
 * {@code dashscope-embedding} 熔断器（{@link AiResilience#executeEmbedding}，禁止 synchronized，RED-07）；
 * 再进行只读检索事务。日志不打印 query 明文（仅长度/错误类型，MDC 透传 traceId）。
 */
@Slf4j
@Component
public class RagRetriever {

    /** text-embedding-v3 输出维度，与 {@code rag_chunks.embedding vector(1024)} 一致（D-M2-01）。 */
    public static final int EMBEDDING_DIMENSIONS = 1024;

    private final EmbeddingModel embeddingModel;
    private final RagSearchRepository ragSearchRepository;
    private final AiResilience aiResilience;

    public RagRetriever(EmbeddingModel embeddingModel,
                        RagSearchRepository ragSearchRepository,
                        AiResilience aiResilience) {
        this.embeddingModel = embeddingModel;
        this.ragSearchRepository = ragSearchRepository;
        this.aiResilience = aiResilience;
    }

    /**
     * 检索 Top-K chunk。
     *
     * @throws BizException {@code 7003} embedding/DB 依赖失败（调用方按场景降级）
     */
    public List<RetrievedChunk> retrieve(RetrievalQuery query) {
        float[] embedding = embedQuery(query.query());
        try {
            return ragSearchRepository.search(query, embedding);
        } catch (RuntimeException e) {
            log.warn("rag search failed queryLength={} topK={} error={}",
                    query.query().length(), query.topK(), e.getClass().getSimpleName());
            throw new BizException(ErrorCode.AI_DEPENDENCY_TIMEOUT, "检索依赖超时");
        }
    }

    private float[] embedQuery(String text) {
        try {
            // T2.8：embedding 调用经 dashscope-embedding 熔断器（OPEN 时 CallNotPermittedException 直接短路）
            float[] embedding = aiResilience.executeEmbedding(() -> embeddingModel.embed(text));
            if (embedding == null || embedding.length != EMBEDDING_DIMENSIONS) {
                throw new IllegalStateException("embedding 维度必须为 " + EMBEDDING_DIMENSIONS);
            }
            return embedding;
        } catch (RuntimeException e) {
            log.warn("rag query embedding failed queryLength={} error={}",
                    text.length(), e.getClass().getSimpleName());
            throw new BizException(ErrorCode.AI_DEPENDENCY_TIMEOUT, "检索依赖超时");
        }
    }
}
