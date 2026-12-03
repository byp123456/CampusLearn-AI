package com.campuslearn.ai.rag.search;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.rag.retrieval.RagRetriever;
import com.campuslearn.ai.rag.retrieval.RetrievalQuery;
import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import com.campuslearn.ai.rag.search.api.dto.RagSearchChunk;
import com.campuslearn.ai.rag.search.api.dto.RagSearchRequest;
import com.campuslearn.ai.rag.search.api.dto.RagSearchResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T2.5 检索服务单测（不依赖 PG/网络）：参数缺省与校验、检索参数下传、DTO 映射与 similarity 舍入。
 *
 * <p>真实 PG 检索行为由 {@link RagSearchIntegrationTest} 覆盖（禁 mock PG 核心），
 * 本类只验证编排/校验/映射等纯逻辑。
 */
class RagSearchServiceTest {

    private static final long COURSE_ID = 20001L;
    private static final String TRACE_ID = "trace-search-unit";

    private RagRetriever ragRetriever;
    private AiProperties aiProperties;
    private RagSearchService ragSearchService;

    @BeforeEach
    void setUp() {
        ragRetriever = mock(RagRetriever.class);
        aiProperties = new AiProperties();
        aiProperties.getRag().setTopK(5);
        aiProperties.getRag().setEfSearch(40);
        ragSearchService = new RagSearchService(ragRetriever, aiProperties);
    }

    @Test
    @DisplayName("缺省参数：topK/efSearch 取配置、onShelfOnly 缺省 true，并原样下传检索")
    void appliesDefaultsAndDelegatesRetrieval() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(900011L, 90001L, COURSE_ID, "Spring Boot 文档", 0, "chunk 内容", 1.0d)));

        RagSearchResponse response = ragSearchService.search(
                new RagSearchRequest(COURSE_ID, "自动配置原理", null, null, null, TRACE_ID));

        ArgumentCaptor<RetrievalQuery> captor = ArgumentCaptor.forClass(RetrievalQuery.class);
        verify(ragRetriever).retrieve(captor.capture());
        RetrievalQuery query = captor.getValue();
        assertEquals(List.of(COURSE_ID), query.courseIds());
        assertEquals("自动配置原理", query.query());
        assertEquals(5, query.topK());
        assertEquals(40, query.efSearch());
        assertTrue(query.onShelfOnly());

        assertEquals(1, response.chunks().size());
        RagSearchChunk chunk = response.chunks().get(0);
        assertEquals(900011L, chunk.chunkId());
        assertEquals(90001L, chunk.documentId());
        assertEquals(COURSE_ID, chunk.courseId());
        assertEquals("Spring Boot 文档", chunk.title());
        assertEquals(0, chunk.chunkNo());
        assertEquals("chunk 内容", chunk.content());
    }

    @Test
    @DisplayName("显式参数下传 + similarity 保留 4 位小数（HALF_UP）")
    void passesExplicitParametersAndRoundsSimilarity() {
        when(ragRetriever.retrieve(any())).thenReturn(List.of(
                new RetrievedChunk(900021L, 90002L, COURSE_ID, "标题", 3, "内容", 0.123456789d)));

        RagSearchResponse response = ragSearchService.search(
                new RagSearchRequest(COURSE_ID, "查询", 2, 100, false, TRACE_ID));

        ArgumentCaptor<RetrievalQuery> captor = ArgumentCaptor.forClass(RetrievalQuery.class);
        verify(ragRetriever).retrieve(captor.capture());
        assertEquals(2, captor.getValue().topK());
        assertEquals(100, captor.getValue().efSearch());
        assertEquals(false, captor.getValue().onShelfOnly());

        BigDecimal similarity = response.chunks().get(0).similarity();
        assertEquals(4, similarity.scale());
        assertEquals(0, new BigDecimal("0.1235").compareTo(similarity));
    }

    @Test
    @DisplayName("topK/efSearch 越界 → 1001 且不触发检索（防御性校验，契约 §11.6）")
    void invalidPagingParametersRejected() {
        assertParamInvalid(new RagSearchRequest(COURSE_ID, "查询", 0, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, "查询", 21, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, "查询", null, 0, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, "查询", null, 1001, true, TRACE_ID));
        verify(ragRetriever, never()).retrieve(any());
    }

    @Test
    @DisplayName("courseId/query/traceId 非法 → 1001 且不触发检索")
    void invalidRequiredParametersRejected() {
        assertParamInvalid(new RagSearchRequest(null, "查询", null, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(0L, "查询", null, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, null, null, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, " ", null, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, "a".repeat(501), null, null, true, TRACE_ID));
        assertParamInvalid(new RagSearchRequest(COURSE_ID, "查询", null, null, true, ""));
        verify(ragRetriever, never()).retrieve(any());
    }

    private void assertParamInvalid(RagSearchRequest request) {
        BizException exception = assertThrows(BizException.class, () -> ragSearchService.search(request));
        assertEquals(ErrorCode.PARAM_INVALID.code(), exception.errorCode().code());
    }
}
