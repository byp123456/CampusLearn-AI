package com.campuslearn.ai.rag.retrieval;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.resilience.AiResilience;
import com.campuslearn.ai.support.TestEmbeddingModel;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T2.5/T2.8 检索器单测：query embedding（1024 维，经 embedding 熔断器）→ PG 检索委派；
 * embedding/DB 失败映射 7003（§11.6 错误语义）；embedding 熔断 OPEN 时短路不调用模型。
 *
 * <p>真实 PG 检索由 {@link com.campuslearn.ai.rag.search.RagSearchIntegrationTest} 覆盖，
 * 本类只验证异常转换与调用编排（不 mock PG 核心行为）。
 */
class RagRetrieverTest {

    private EmbeddingModel embeddingModel;
    private RagSearchRepository ragSearchRepository;
    private CircuitBreakerRegistry circuitBreakerRegistry;
    private RagRetriever ragRetriever;
    private RetrievalQuery query;

    @BeforeEach
    void setUp() {
        embeddingModel = mock(EmbeddingModel.class);
        ragSearchRepository = mock(RagSearchRepository.class);
        circuitBreakerRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .failureRateThreshold(50.0f)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
        ragRetriever = new RagRetriever(embeddingModel, ragSearchRepository,
                new AiResilience(circuitBreakerRegistry));
        query = new RetrievalQuery(List.of(20001L), "自动配置原理", 5, 40, true);
    }

    @Test
    @DisplayName("正常：embed(query) 结果与检索参数原样下传，返回 chunk 列表")
    void embedsQueryThenSearches() {
        float[] embedding = TestEmbeddingModel.deterministicVector("自动配置原理");
        when(embeddingModel.embed("自动配置原理")).thenReturn(embedding);
        List<RetrievedChunk> expected = List.of(
                new RetrievedChunk(1L, 90001L, 20001L, "文档", 0, "内容", 0.99d));
        when(ragSearchRepository.search(eq(query), any(float[].class))).thenReturn(expected);

        List<RetrievedChunk> actual = ragRetriever.retrieve(query);

        assertSame(expected, actual);
        ArgumentCaptor<float[]> captor = ArgumentCaptor.forClass(float[].class);
        verify(ragSearchRepository).search(eq(query), captor.capture());
        assertArrayEquals(embedding, captor.getValue(), 0.0f);
    }

    @Test
    @DisplayName("embedding 抛异常 → 7003，不再访问 PG")
    void embeddingFailureMapsTo7003() {
        when(embeddingModel.embed(any(String.class))).thenThrow(new IllegalStateException("dashscope timeout"));

        BizException exception = assertThrows(BizException.class, () -> ragRetriever.retrieve(query));
        assertEquals(ErrorCode.AI_DEPENDENCY_TIMEOUT.code(), exception.errorCode().code());
        verify(ragSearchRepository, never()).search(any(), any(float[].class));
    }

    @Test
    @DisplayName("embedding 维度非 1024 → 7003（模型/配置异常按依赖失败处理）")
    void wrongDimensionsMapsTo7003() {
        when(embeddingModel.embed(any(String.class))).thenReturn(new float[512]);

        BizException exception = assertThrows(BizException.class, () -> ragRetriever.retrieve(query));
        assertEquals(ErrorCode.AI_DEPENDENCY_TIMEOUT.code(), exception.errorCode().code());
        verify(ragSearchRepository, never()).search(any(), any(float[].class));
    }

    @Test
    @DisplayName("PG 检索抛 DataAccessException → 7003（检索依赖超时/失败）")
    void databaseFailureMapsTo7003() {
        when(embeddingModel.embed(any(String.class)))
                .thenReturn(TestEmbeddingModel.deterministicVector("自动配置原理"));
        when(ragSearchRepository.search(any(), any(float[].class)))
                .thenThrow(new DataAccessResourceFailureException("pg timeout"));

        BizException exception = assertThrows(BizException.class, () -> ragRetriever.retrieve(query));
        assertEquals(ErrorCode.AI_DEPENDENCY_TIMEOUT.code(), exception.errorCode().code());
    }

    @Test
    @DisplayName("embedding 熔断 OPEN → 短路不调用 EmbeddingModel，映射 7003（答疑层再兜底）")
    void embeddingCircuitOpenShortCircuitsWithoutCallingModel() {
        circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER)
                .transitionToOpenState();

        BizException exception = assertThrows(BizException.class, () -> ragRetriever.retrieve(query));
        assertEquals(ErrorCode.AI_DEPENDENCY_TIMEOUT.code(), exception.errorCode().code());
        verify(embeddingModel, never()).embed(any(String.class));
        verify(ragSearchRepository, never()).search(any(), any(float[].class));
        assertEquals(CircuitBreaker.State.OPEN,
                circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER).getState());
    }
}
