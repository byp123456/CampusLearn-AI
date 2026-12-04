package com.campuslearn.ai.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.LowConfidenceQueryCommand;
import com.campuslearn.ai.dto.LowConfidenceQueryPageResult;
import com.campuslearn.ai.dto.QualityMetricsCommand;
import com.campuslearn.ai.dto.QualityMetricsResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.ai.vo.LowConfidenceQueryVO;
import com.campuslearn.ai.vo.QualityMetricsVO;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * M3 T3.7/T3.8 质量台应用服务单测（{@code Implements.md} v1.5.1 §9.1/§9.2）：
 * 参数守门（分页/from·to/fallbackType/granularity）、内部转发命令、分页字段兜底、VO 映射、
 * 内部错误码脱敏映射（1001/3001/7002/7003 与网络异常）。
 */
class AiQualityAdminServiceImplTest {

    private InternalAiClient internalAiClient;
    private AiQualityAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        internalAiClient = mock(InternalAiClient.class);
        service = new AiQualityAdminServiceImpl(internalAiClient);
    }

    // ------------------------------------------------------------------ §9.1 列表

    @Test
    @DisplayName("列表：转发命令字段完整，结果映射 records + 分页字段")
    void listForwardsCommandAndMapsPage() {
        LowConfidenceQueryPageResult.Item item = new LowConfidenceQueryPageResult.Item(
                42L, "trace-q-1", 10001L, 20001L, "a".repeat(64), "脱敏预览",
                new BigDecimal("0.1234"), "FAQ", "2026-12-04T10:00:00+08:00");
        when(internalAiClient.lowConfidenceQueries(any())).thenReturn(
                new LowConfidenceQueryPageResult(List.of(item), 2L, 5L, 11L, 3L));

        PageResult<LowConfidenceQueryVO> page = service.listLowConfidence(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00",
                20001L, "faq", 2, 5);

        ArgumentCaptor<LowConfidenceQueryCommand> captor =
                ArgumentCaptor.forClass(LowConfidenceQueryCommand.class);
        verify(internalAiClient).lowConfidenceQueries(captor.capture());
        assertEquals("2026-12-04T00:00:00+08:00", captor.getValue().from());
        assertEquals("2026-12-04T23:59:59+08:00", captor.getValue().to());
        assertEquals(20001L, captor.getValue().courseId());
        assertEquals(FallbackType.FAQ, captor.getValue().fallbackType());
        assertEquals(2, captor.getValue().page());
        assertEquals(5, captor.getValue().pageSize());

        assertEquals(2, page.page());
        assertEquals(5, page.pageSize());
        assertEquals(11, page.total());
        assertEquals(3, page.totalPages());
        LowConfidenceQueryVO vo = page.records().get(0);
        assertEquals(42L, vo.id());
        assertEquals("trace-q-1", vo.traceId());
        assertEquals(new BigDecimal("0.1234"), vo.topSimilarity());
        assertEquals("FAQ", vo.fallbackType());
    }

    @Test
    @DisplayName("列表：ai-service 缺失分页字段时按请求/记录数兜底；records=null 视为空数组")
    void listFallsBackWhenPaginationFieldsMissing() {
        when(internalAiClient.lowConfidenceQueries(any())).thenReturn(
                new LowConfidenceQueryPageResult(null, null, null, 11L, null));

        PageResult<LowConfidenceQueryVO> page = service.listLowConfidence(
                null, null, null, null, 2, 5);

        assertTrue(page.records().isEmpty());
        assertEquals(2, page.page());
        assertEquals(5, page.pageSize());
        assertEquals(11, page.total());
        assertEquals(3, page.totalPages());
    }

    @Test
    @DisplayName("列表参数守门：分页/深翻页 1002；courseId/fallbackType/from·to 非法 1001（不调用内部接口）")
    void listValidatesParameters() {
        assertBiz(ErrorCode.PAGINATION_INVALID, () ->
                service.listLowConfidence(null, null, null, null, 0, 10));
        assertBiz(ErrorCode.PAGINATION_INVALID, () ->
                service.listLowConfidence(null, null, null, null, 1, 101));
        assertBiz(ErrorCode.PAGINATION_INVALID, () ->
                service.listLowConfidence(null, null, null, null, 101, 100));
        assertBiz(ErrorCode.PARAM_INVALID, () ->
                service.listLowConfidence(null, null, 0L, null, 1, 10));
        assertBiz(ErrorCode.PARAM_INVALID, () ->
                service.listLowConfidence(null, null, null, "BOGUS", 1, 10));
        assertBiz(ErrorCode.PARAM_INVALID, () ->
                service.listLowConfidence("2026-12-04", null, null, null, 1, 10));
        assertBiz(ErrorCode.PARAM_INVALID, () ->
                service.listLowConfidence("2026-12-04T10:00:00+08:00",
                        "2026-12-04T09:00:00+08:00", null, null, 1, 10));
        verify(internalAiClient, never()).lowConfidenceQueries(any());
    }

    @Test
    @DisplayName("列表：内部错误映射（1001→400/1001、3001→404/3001、不可用→503/7002；未知异常原样抛）")
    void listMapsInternalErrors() {
        doThrow(new AiServiceException(1001, 400, "t", "参数校验失败"))
                .when(internalAiClient).lowConfidenceQueries(any());
        assertBiz(ErrorCode.PARAM_INVALID, () -> service.listLowConfidence(null, null, null, null, 1, 10));

        doThrow(new AiServiceException(3001, 404, "t", "不存在"))
                .when(internalAiClient).lowConfidenceQueries(any());
        assertBiz(ErrorCode.RESOURCE_NOT_FOUND, () ->
                service.listLowConfidence(null, null, null, null, 1, 10));

        doThrow(AiServiceUnavailableException.networkFailure(
                "GET /internal/v1/quality/low-confidence", new java.net.ConnectException("refused")))
                .when(internalAiClient).lowConfidenceQueries(any());
        assertBiz(ErrorCode.AI_UNAVAILABLE, () ->
                service.listLowConfidence(null, null, null, null, 1, 10));

        IllegalStateException programmingError = new IllegalStateException("bug");
        doThrow(programmingError).when(internalAiClient).lowConfidenceQueries(any());
        assertSame(programmingError, assertThrows(IllegalStateException.class,
                () -> service.listLowConfidence(null, null, null, null, 1, 10)));
    }

    // ------------------------------------------------------------------ §9.2 指标

    @Test
    @DisplayName("指标：字段映射 + granularity 缺省 day；null 字段兜底 0，note 原样透传")
    void metricsMapsResultAndDefaultsGranularity() {
        when(internalAiClient.qualityMetrics(any())).thenReturn(new QualityMetricsResult(
                100L, 7L, null, 3L, 1L, 120L, "fallbackCount=low_confidence_queries 区间计数"));

        QualityMetricsVO vo = service.metrics(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00", null);

        ArgumentCaptor<QualityMetricsCommand> captor =
                ArgumentCaptor.forClass(QualityMetricsCommand.class);
        verify(internalAiClient).qualityMetrics(captor.capture());
        assertEquals("day", captor.getValue().granularity());
        assertEquals(100, vo.chatTotal());
        assertEquals(7, vo.fallbackCount());
        assertEquals(0, vo.noCitationCount());
        assertEquals(3, vo.dashscopeFailureCount());
        assertEquals(1, vo.circuitOpenCount());
        assertEquals(120, vo.p95LatencyMs());
        assertTrue(vo.note().contains("low_confidence_queries"));
    }

    @Test
    @DisplayName("指标参数守门：from/to 必填、ISO-8601、from≤to、granularity 仅 hour/day（1001）")
    void metricsValidatesParameters() {
        assertBiz(ErrorCode.PARAM_INVALID, () -> service.metrics(null,
                "2026-12-04T23:59:59+08:00", "day"));
        assertBiz(ErrorCode.PARAM_INVALID, () -> service.metrics(
                "2026-12-04T00:00:00+08:00", null, "day"));
        assertBiz(ErrorCode.PARAM_INVALID, () -> service.metrics(
                "2026-12-04T10:00:00+08:00", "2026-12-04T09:00:00+08:00", "day"));
        assertBiz(ErrorCode.PARAM_INVALID, () -> service.metrics(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00", "week"));
        assertBiz(ErrorCode.PARAM_INVALID, () -> service.metrics(
                "2026-12-04", "2026-12-05", "day"));
        verify(internalAiClient, never()).qualityMetrics(any());
    }

    @Test
    @DisplayName("指标：依赖超时 7003 / 网络不可用 7002 映射（不泄露内部细节）")
    void metricsMapsInternalErrors() {
        doThrow(new AiServiceException(7003, 503, "t", "依赖服务超时"))
                .when(internalAiClient).qualityMetrics(any());
        assertBiz(ErrorCode.AI_DEPENDENCY_TIMEOUT, () -> service.metrics(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00", "hour"));

        doThrow(AiServiceUnavailableException.signingNotConfigured("GET /internal/v1/quality/metrics"))
                .when(internalAiClient).qualityMetrics(any());
        assertBiz(ErrorCode.AI_UNAVAILABLE, () -> service.metrics(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00", "hour"));
    }

    // ------------------------------------------------------------------ helpers

    private static void assertBiz(ErrorCode expected, Runnable action) {
        BizException exception = assertThrows(BizException.class, action::run);
        assertEquals(expected, exception.getErrorCode());
    }
}
