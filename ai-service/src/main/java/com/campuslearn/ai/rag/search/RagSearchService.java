package com.campuslearn.ai.rag.search;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.rag.retrieval.RagRetriever;
import com.campuslearn.ai.rag.retrieval.RetrievalQuery;
import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import com.campuslearn.ai.rag.retrieval.Similarity;
import com.campuslearn.ai.rag.search.api.dto.RagSearchChunk;
import com.campuslearn.ai.rag.search.api.dto.RagSearchRequest;
import com.campuslearn.ai.rag.search.api.dto.RagSearchResponse;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 内部检索调试应用服务（{@code Implements.md} v1.4 §11.6 / T2.5）。
 *
 * <p>职责：参数防御性校验 + 缺省值回退（topK/efSearch/onShelfOnly）+ 委派 {@link RagRetriever}
 * + 响应映射（similarity 保留 4 位小数）。真实检索由 {@link RagRetriever} + PG 完成。
 */
@Service
public class RagSearchService {

    /** 契约 §11.6：topK 1–20。 */
    public static final int MIN_TOP_K = 1;
    public static final int MAX_TOP_K = 20;
    /** 契约 §11.6：efSearch 1–1000。 */
    public static final int MIN_EF_SEARCH = 1;
    public static final int MAX_EF_SEARCH = 1000;
    /** 契约 §11.6：query 1–500。 */
    public static final int MAX_QUERY_LENGTH = 500;
    /** 契约 §11 通用约定：traceId ≤64。 */
    public static final int MAX_TRACE_ID_LENGTH = 64;

    private final RagRetriever ragRetriever;
    private final AiProperties aiProperties;

    public RagSearchService(RagRetriever ragRetriever, AiProperties aiProperties) {
        this.ragRetriever = ragRetriever;
        this.aiProperties = aiProperties;
    }

    /**
     * 执行检索调试（只读幂等）。
     *
     * @throws BizException {@code 1001} 参数非法；{@code 7003} 检索依赖失败（embedding/DB）
     */
    public RagSearchResponse search(RagSearchRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        Long courseId = request.courseId();
        if (courseId == null || courseId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        String query = request.query();
        if (query == null || query.isBlank() || query.length() > MAX_QUERY_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "query 长度必须为 1–" + MAX_QUERY_LENGTH);
        }
        String traceId = request.traceId();
        if (traceId == null || traceId.isBlank() || traceId.length() > MAX_TRACE_ID_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "traceId 必填且长度 ≤" + MAX_TRACE_ID_LENGTH);
        }

        int topK = resolveTopK(request.topK());
        int efSearch = resolveEfSearch(request.efSearch());
        boolean onShelfOnly = resolveOnShelfOnly(request.onShelfOnly());

        List<RetrievedChunk> chunks = ragRetriever.retrieve(
                new RetrievalQuery(List.of(courseId), query, topK, efSearch, onShelfOnly));
        List<RagSearchChunk> mapped = chunks.stream()
                .map(chunk -> new RagSearchChunk(
                        chunk.chunkId(),
                        chunk.documentId(),
                        chunk.courseId(),
                        chunk.title(),
                        chunk.chunkNo(),
                        chunk.content(),
                        Similarity.round4(chunk.similarity())))
                .toList();
        return new RagSearchResponse(mapped);
    }

    int resolveTopK(Integer requested) {
        int topK = requested != null ? requested : aiProperties.getRag().getTopK();
        if (topK < MIN_TOP_K || topK > MAX_TOP_K) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "topK 必须在 " + MIN_TOP_K + "–" + MAX_TOP_K + " 之间");
        }
        return topK;
    }

    int resolveEfSearch(Integer requested) {
        int efSearch = requested != null ? requested : aiProperties.getRag().getEfSearch();
        if (efSearch < MIN_EF_SEARCH || efSearch > MAX_EF_SEARCH) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "efSearch 必须在 " + MIN_EF_SEARCH + "–" + MAX_EF_SEARCH + " 之间");
        }
        return efSearch;
    }

    static boolean resolveOnShelfOnly(Boolean requested) {
        return requested == null || requested;
    }
}
