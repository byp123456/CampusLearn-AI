package com.campuslearn.ai.quality;

import com.campuslearn.ai.chat.AiChatMetrics;
import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.quality.api.dto.LowConfidenceQueryItem;
import com.campuslearn.ai.quality.api.dto.LowConfidenceQueryPageResponse;
import com.campuslearn.ai.quality.api.dto.QualityMetricsResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * M3 T3.7 质量台查询服务单测（{@code Implements.md} v1.5.1 §11.9.1/§11.9.2）：
 * 分页默认值/守门、筛选参数解析与传递、行映射（ISO-8601 +08:00 / 4 位小数）、
 * 指标数据源与诚实口径（note / 恒 0 / 计数器 / 熔断采样 / p95）。
 */
class QualityQueryServiceTest {

    private LowConfidenceQualityRepository repository;
    private SimpleMeterRegistry meterRegistry;
    private AiChatMetrics aiChatMetrics;
    private CircuitBreakerRegistry circuitBreakerRegistry;
    private QualityQueryService service;

    @BeforeEach
    void setUp() {
        repository = mock(LowConfidenceQualityRepository.class);
        meterRegistry = new SimpleMeterRegistry();
        aiChatMetrics = new AiChatMetrics(meterRegistry);
        circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults();
        service = new QualityQueryService(repository, meterRegistry, circuitBreakerRegistry);
    }

    // ------------------------------------------------------------------ §11.9.1 列表

    @Test
    @DisplayName("默认分页：page=1/pageSize=10；total=0 时不执行分页查询，返回空数组 + totalPages=0")
    void defaultsPageAndReturnsEmpty() {
        when(repository.count(any())).thenReturn(0L);

        LowConfidenceQueryPageResponse response = service.listLowConfidence(null, null, null, null, null, null);

        assertEquals(1, response.page());
        assertEquals(10, response.pageSize());
        assertEquals(0, response.total());
        assertEquals(0, response.totalPages());
        assertTrue(response.records().isEmpty());
        verify(repository, never()).findPage(any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("行映射：契约字段齐全，createdAt 为 ISO-8601 +08:00，topSimilarity 保留 4 位小数")
    void mapsRowsToContractFields() {
        LowConfidenceQueryRow row = new LowConfidenceQueryRow(
                42L, "trace-quality-1", 10001L, 20001L, "a".repeat(64), "脱敏预览",
                new BigDecimal("0.1234"), FallbackType.FAQ,
                LocalDateTime.of(2026, 12, 4, 10, 30, 0));
        when(repository.count(any())).thenReturn(1L);
        when(repository.findPage(any(), anyInt(), anyInt())).thenReturn(List.of(row));

        LowConfidenceQueryPageResponse response = service.listLowConfidence(1, 10, null, null, null, null);

        LowConfidenceQueryItem item = response.records().get(0);
        assertEquals(42L, item.id());
        assertEquals("trace-quality-1", item.traceId());
        assertEquals(10001L, item.userId());
        assertEquals(20001L, item.courseId());
        assertEquals("a".repeat(64), item.queryHash());
        assertEquals("脱敏预览", item.queryPreview());
        assertEquals(new BigDecimal("0.1234"), item.topSimilarity());
        assertEquals("FAQ", item.fallbackType());
        assertEquals("2026-12-04T10:30:00+08:00", item.createdAt());
        assertEquals(1, response.totalPages());
    }

    @Test
    @DisplayName("筛选参数：ISO-8601（+08:00 与 UTC Z 等价换算）→ Asia/Shanghai；courseId/fallbackType 大小写不敏感")
    void parsesFiltersAndConvertsToShanghai() {
        when(repository.count(any())).thenReturn(0L);

        service.listLowConfidence(2, 20,
                "2026-12-03T16:00:00Z", "2026-12-04T10:00:00+08:00",
                20001L, "faq");

        ArgumentCaptor<LowConfidenceQueryFilter> captor = ArgumentCaptor.forClass(LowConfidenceQueryFilter.class);
        verify(repository).count(captor.capture());
        LowConfidenceQueryFilter filter = captor.getValue();
        assertEquals(LocalDateTime.of(2026, 12, 4, 0, 0, 0), filter.from(), "UTC Z 应换算为上海时间");
        assertEquals(LocalDateTime.of(2026, 12, 4, 10, 0, 0), filter.to());
        assertEquals(20001L, filter.courseId());
        assertEquals(FallbackType.FAQ, filter.fallbackType());
    }

    @Test
    @DisplayName("分页查询：count 与 findPage 使用同一过滤条件，offset=(page-1)*pageSize")
    void pagesWithOffset() {
        when(repository.count(any())).thenReturn(25L);
        when(repository.findPage(any(), anyInt(), anyInt())).thenReturn(List.of());

        LowConfidenceQueryPageResponse response = service.listLowConfidence(3, 10, null, null, null, null);

        verify(repository).findPage(any(), org.mockito.ArgumentMatchers.eq(10),
                org.mockito.ArgumentMatchers.eq(20));
        assertEquals(25, response.total());
        assertEquals(3, response.totalPages());
    }

    @ParameterizedTest(name = "参数非法：page={0}, pageSize={1}, from={2}, to={3}, courseId={4}, fallbackType={5}")
    @CsvSource(nullValues = "NULL", value = {
            "0, 10, NULL, NULL, NULL, NULL",
            "-1, 10, NULL, NULL, NULL, NULL",
            "1, 0, NULL, NULL, NULL, NULL",
            "1, 101, NULL, NULL, NULL, NULL",
            "1, 10, NULL, NULL, 0, NULL",
            "1, 10, NULL, NULL, -5, NULL",
            "1, 10, NULL, NULL, NULL, BOGUS",
            "1, 10, 2026-12-04, NULL, NULL, NULL"
    })
    @DisplayName("§11.9.1 参数非法 → 1001（page/pageSize/courseId/fallbackType/from/to）")
    void rejectsInvalidParameters(int page, int pageSize, String from, String to,
                                 Long courseId, String fallbackType) {
        BizException ex = assertThrows(BizException.class,
                () -> service.listLowConfidence(page, pageSize, from, to, courseId, fallbackType));
        assertEquals(ErrorCode.PARAM_INVALID, ex.errorCode());
        verify(repository, never()).count(any());
    }

    @Test
    @DisplayName("from 晚于 to → 1001；深翻页 page*pageSize>10000 → 1002")
    void rejectsInvertedRangeAndDeepPagination() {
        BizException inverted = assertThrows(BizException.class,
                () -> service.listLowConfidence(1, 10,
                        "2026-12-04T10:00:00+08:00", "2026-12-04T09:00:00+08:00", null, null));
        assertEquals(ErrorCode.PARAM_INVALID, inverted.errorCode());

        BizException deep = assertThrows(BizException.class,
                () -> service.listLowConfidence(101, 100, null, null, null, null));
        assertEquals(ErrorCode.PAGINATION_INVALID, deep.errorCode());
        verify(repository, never()).count(any());
    }

    // ------------------------------------------------------------------ §11.9.2 指标

    @Test
    @DisplayName("指标口径：fallbackCount 取区间 COUNT；chatTotal/dashscopeFailure 取计数器；noCitation 恒 0；p95 取 Timer 分位")
    void metricsCombineHonestSources() {
        aiChatMetrics.recordChat();
        aiChatMetrics.recordChat();
        aiChatMetrics.recordChat();
        aiChatMetrics.recordDashscopeFailure();
        aiChatMetrics.recordDashscopeFailure();
        aiChatMetrics.recordLatency(200_000_000L); // 200ms
        circuitBreakerRegistry.circuitBreaker("dashscope-chat").transitionToOpenState();
        when(repository.count(any())).thenReturn(7L);

        QualityMetricsResponse response = service.metrics(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00", "hour");

        assertEquals(3, response.chatTotal());
        assertEquals(7, response.fallbackCount());
        assertEquals(0, response.noCitationCount());
        assertEquals(2, response.dashscopeFailureCount());
        assertEquals(1, response.circuitOpenCount());
        // Micrometer 客户端分位基于指数直方图，取桶边界（近似值），允许 ±10% 误差；
        // 契约 §11.9.2 亦声明 p95 为近似指标（非严格区间分位）。
        assertTrue(Math.abs(200 - response.p95LatencyMs()) <= 20,
                "p95LatencyMs 应为 200ms 的直方图近似值，实际=" + response.p95LatencyMs());
        assertTrue(response.note().contains("low_confidence_queries"), response.note());
        assertTrue(response.note().contains("自进程启动累计"), response.note());
        assertTrue(response.note().contains("恒为 0"), response.note());
        assertTrue(response.note().contains("granularity=hour"), response.note());
    }

    @Test
    @DisplayName("指标缺省：无指标/无熔断时 chatTotal/dashscopeFailure/circuitOpen/p95 均为 0，note 正常")
    void metricsDefaultsToZerosWhenMetersAbsent() {
        QualityQueryService bareService = new QualityQueryService(repository,
                new SimpleMeterRegistry(), CircuitBreakerRegistry.ofDefaults());
        when(repository.count(any())).thenReturn(0L);

        QualityMetricsResponse response = bareService.metrics(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:00:00+08:00", null);

        assertEquals(0, response.chatTotal());
        assertEquals(0, response.fallbackCount());
        assertEquals(0, response.noCitationCount());
        assertEquals(0, response.dashscopeFailureCount());
        assertEquals(0, response.circuitOpenCount());
        assertEquals(0, response.p95LatencyMs());
        assertTrue(response.note().contains("granularity=day"));
    }

    @ParameterizedTest(name = "指标参数非法：from={0}, to={1}, granularity={2}")
    @CsvSource(value = {
            "null, 2026-12-04T10:00:00+08:00, day",
            "2026-12-04T10:00:00+08:00, null, day",
            "2026-12-04T10:00:00+08:00, 2026-12-04T09:00:00+08:00, day",
            "2026-12-04T00:00:00+08:00, 2026-12-04T10:00:00+08:00, week",
            "2026-12-04, 2026-12-05, day"
    }, nullValues = "null")
    @DisplayName("§11.9.2 指标参数非法 → 1001（from/to 必填、from≤to、granularity 仅 hour/day）")
    void rejectsInvalidMetricsParameters(String from, String to, String granularity) {
        BizException ex = assertThrows(BizException.class, () -> service.metrics(from, to, granularity));
        assertEquals(ErrorCode.PARAM_INVALID, ex.errorCode());
        verify(repository, never()).count(any());
    }

    // ------------------------------------------------------------------ 时间区间辅助

    @Test
    @DisplayName("时间区间：from/to 均可选（列表接口），单边区间合法；to 为空时不限制上界")
    void allowsOpenEndedRangeForList() {
        when(repository.count(any())).thenReturn(0L);

        service.listLowConfidence(1, 10, "2026-12-04T00:00:00+08:00", null, null, null);

        ArgumentCaptor<LowConfidenceQueryFilter> captor = ArgumentCaptor.forClass(LowConfidenceQueryFilter.class);
        verify(repository).count(captor.capture());
        assertEquals(LocalDateTime.of(2026, 12, 4, 0, 0, 0), captor.getValue().from());
        assertNull(captor.getValue().to());
        assertNull(captor.getValue().courseId());
    }
}
