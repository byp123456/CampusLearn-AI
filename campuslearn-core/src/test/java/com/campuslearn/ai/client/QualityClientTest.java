package com.campuslearn.ai.client;

import com.campuslearn.ai.config.InternalAiProperties;
import com.campuslearn.ai.dto.LowConfidenceQueryCommand;
import com.campuslearn.ai.dto.LowConfidenceQueryPageResult;
import com.campuslearn.ai.dto.QualityMetricsCommand;
import com.campuslearn.ai.dto.QualityMetricsResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 业务侧质量台内部客户端契约测试（M3 T3.7，{@code Implements.md} v1.5.1 §11.9）：
 * 用 {@link MockRestServiceServer} 捕获真实 RestClient 出站请求，断言
 * <ul>
 *   <li>路径 {@code /internal/v1/quality/low-confidence|metrics}、GET、四件套内部签名头 + X-Trace-Id；</li>
 *   <li>query 参数规范化（按编码后 key 字典序、可选参数缺省不发送）参与签名；</li>
 *   <li>响应 data 解析（records/page 字段、指标 6 字段 + note）与错误映射。</li>
 * </ul>
 */
class QualityClientTest {

    private static final String SECRET = "unit-test-secret";
    private static final String CALLER = "business-monolith";
    private static final String BASE_URL = "http://ai-service.test:8081";
    /** 排序后的 query（from/to 的 ':' 编码为 %3A、'+' 编码为 %2B，与内部签名规范一致）。 */
    private static final String ENCODED_FROM = "2026-12-04T00%3A00%3A00%2B08%3A00";
    private static final String ENCODED_TO = "2026-12-04T23%3A59%3A59%2B08%3A00";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockRestServiceServer server;
    private InternalAiClient client;

    @BeforeEach
    void setUp() {
        TraceContext.clear();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        InternalAiProperties properties = new InternalAiProperties(
                BASE_URL, 2000, 5000, CALLER,
                new InternalAiProperties.InternalSign(SECRET, ""));
        client = new InternalAiClientImpl(
                builder.build(), new InternalSigner(SECRET, "", CALLER), objectMapper, properties);
    }

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    @DisplayName("lowConfidenceQueries：GET + 排序 query（courseId/fallbackType/from/page/pageSize/to）+ 签名头 + 解析分页 records")
    void lowConfidenceQueries_signsSortedQueryAndParsesPage() {
        TraceContext.set("trace-quality-client-0001");
        String expectedQuery = "courseId=20001&fallbackType=FAQ&from=" + ENCODED_FROM
                + "&page=2&pageSize=10&to=" + ENCODED_TO;
        server.expect(requestTo(BASE_URL + "/internal/v1/quality/low-confidence?" + expectedQuery))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header(InternalSigner.HEADER_SIGN,
                        org.hamcrest.Matchers.matchesPattern("[0-9a-f]{64}")))
                .andExpect(header(InternalSigner.HEADER_TIMESTAMP,
                        org.hamcrest.Matchers.matchesPattern("\\d+")))
                .andExpect(header(InternalSigner.HEADER_NONCE,
                        org.hamcrest.Matchers.matchesPattern("[0-9a-fA-F-]{36}")))
                .andExpect(header(InternalSigner.HEADER_CALLER, CALLER))
                .andExpect(header(TraceContext.HEADER, "trace-quality-client-0001"))
                .andExpect(request -> {
                    assertThat(AiSignatureVerifier.bodyBytes(request)).isEmpty();
                    AiSignatureVerifier.assertSigned(request, SECRET);
                })
                .andRespond(withSuccess("""
                        {"code":0,"message":"OK","traceId":"trace-quality-client-0001","data":{
                          "records":[{"id":42,"traceId":"trace-q-1","userId":10001,"courseId":20001,
                                      "queryHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                                      "queryPreview":"脱敏预览","topSimilarity":0.1234,"fallbackType":"FAQ",
                                      "createdAt":"2026-12-04T10:00:00+08:00"}],
                          "page":2,"pageSize":10,"total":11,"totalPages":2}}
                        """, MediaType.APPLICATION_JSON));

        LowConfidenceQueryPageResult result = client.lowConfidenceQueries(new LowConfidenceQueryCommand(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00",
                20001L, FallbackType.FAQ, 2, 10));

        assertThat(result.records()).hasSize(1);
        LowConfidenceQueryPageResult.Item item = result.records().get(0);
        assertThat(item.id()).isEqualTo(42L);
        assertThat(item.traceId()).isEqualTo("trace-q-1");
        assertThat(item.userId()).isEqualTo(10001L);
        assertThat(item.courseId()).isEqualTo(20001L);
        assertThat(item.queryHash()).hasSize(64);
        assertThat(item.queryPreview()).isEqualTo("脱敏预览");
        assertThat(item.topSimilarity()).isEqualByComparingTo(new BigDecimal("0.1234"));
        assertThat(item.fallbackType()).isEqualTo("FAQ");
        assertThat(item.createdAt()).isEqualTo("2026-12-04T10:00:00+08:00");
        assertThat(result.page()).isEqualTo(2L);
        assertThat(result.pageSize()).isEqualTo(10L);
        assertThat(result.total()).isEqualTo(11L);
        assertThat(result.totalPages()).isEqualTo(2L);
        server.verify();
    }

    @Test
    @DisplayName("lowConfidenceQueries：可选筛选缺省时不发送 query（仅 page/pageSize）")
    void lowConfidenceQueries_omitsOptionalFilters() {
        server.expect(requestTo(BASE_URL + "/internal/v1/quality/low-confidence?page=1&pageSize=10"))
                .andExpect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withSuccess("""
                        {"code":0,"message":"OK","traceId":"t",
                         "data":{"records":[],"page":1,"pageSize":10,"total":0,"totalPages":0}}
                        """, MediaType.APPLICATION_JSON));

        LowConfidenceQueryPageResult result = client.lowConfidenceQueries(
                new LowConfidenceQueryCommand(null, null, null, null, 1, 10));

        assertThat(result.records()).isEmpty();
        assertThat(result.total()).isZero();
        server.verify();
    }

    @Test
    @DisplayName("qualityMetrics：GET 排序 query（from/granularity/to）+ 解析 6 字段与 note 口径")
    void qualityMetrics_signsQueryAndParsesResult() {
        TraceContext.set("trace-quality-client-0002");
        String expectedQuery = "from=" + ENCODED_FROM + "&granularity=hour&to=" + ENCODED_TO;
        server.expect(requestTo(BASE_URL + "/internal/v1/quality/metrics?" + expectedQuery))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header(TraceContext.HEADER, "trace-quality-client-0002"))
                .andExpect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withSuccess("""
                        {"code":0,"message":"OK","traceId":"trace-quality-client-0002","data":{
                          "chatTotal":100,"fallbackCount":7,"noCitationCount":0,
                          "dashscopeFailureCount":3,"circuitOpenCount":1,"p95LatencyMs":120,
                          "note":"fallbackCount=low_confidence_queries 区间计数"}}
                        """, MediaType.APPLICATION_JSON));

        QualityMetricsResult result = client.qualityMetrics(new QualityMetricsCommand(
                "2026-12-04T00:00:00+08:00", "2026-12-04T23:59:59+08:00", "hour"));

        assertThat(result.chatTotal()).isEqualTo(100L);
        assertThat(result.fallbackCount()).isEqualTo(7L);
        assertThat(result.noCitationCount()).isZero();
        assertThat(result.dashscopeFailureCount()).isEqualTo(3L);
        assertThat(result.circuitOpenCount()).isEqualTo(1L);
        assertThat(result.p95LatencyMs()).isEqualTo(120L);
        assertThat(result.note()).contains("low_confidence_queries");
        server.verify();
    }

    @Test
    @DisplayName("qualityMetrics：内部 7003 → AiServiceException，toPublicErrorCode=7003（不泄露内部细节）")
    void qualityMetrics_mapsInternalDependencyTimeout() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(
                        BASE_URL + "/internal/v1/quality/metrics")))
                .andExpect(request -> AiSignatureVerifier.assertSigned(request, SECRET))
                .andRespond(withStatus(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":7003,\"message\":\"依赖服务超时\",\"data\":null,"
                                + "\"traceId\":\"trace-ai-7003\"}"));

        AiServiceException exception = org.junit.jupiter.api.Assertions.assertThrows(
                AiServiceException.class, () -> client.qualityMetrics(
                        new QualityMetricsCommand("2026-12-04T00:00:00+08:00",
                                "2026-12-04T23:59:59+08:00", "day")));

        assertThat(exception.getInternalCode()).isEqualTo(7003);
        assertThat(exception.getHttpStatus()).isEqualTo(503);
        assertThat(exception.toPublicErrorCode()).isEqualTo(
                com.campuslearn.common.error.ErrorCode.AI_DEPENDENCY_TIMEOUT);
        assertThat(exception.getMessage()).doesNotContain("内部");
        server.verify();
    }
}
