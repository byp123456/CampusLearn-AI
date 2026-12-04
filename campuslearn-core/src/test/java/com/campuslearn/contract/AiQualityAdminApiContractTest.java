package com.campuslearn.contract;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.LowConfidenceQueryCommand;
import com.campuslearn.ai.dto.LowConfidenceQueryPageResult;
import com.campuslearn.ai.dto.QualityMetricsCommand;
import com.campuslearn.ai.dto.QualityMetricsResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M3 T3.7/T3.8 AI 质量台公网接口 MockMvc 契约测试（{@code Implements.md} v1.5.1 §9.1/§9.2）：
 * 真实安全链（@PreAuthorize OPERATOR/ADMIN），ai-service 内部客户端 Mock 隔离。
 *
 * <p>覆盖：低置信列表分页/筛选转发与字段透传、默认分页、参数 1001/1002、指标 6 字段 + note、
 * granularity 缺省 day、权限 401/403、内部不可用/超时映射 503/7002·7003。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class AiQualityAdminApiContractTest {

    private static final String QUALITY_PATH = "/api/v1/admin/ai/quality";
    private static final String OPERATOR_TOKEN = "quality-operator-token";
    private static final String ADMIN_TOKEN = "quality-admin-token";
    private static final String TEACHER_TOKEN = "quality-teacher-token";
    private static final String FROM = "2026-12-04T00:00:00+08:00";
    private static final String TO = "2026-12-04T23:59:59+08:00";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private RateLimitService rateLimitService;
    @MockBean
    private InternalAiClient internalAiClient;

    private long operatorId;
    private long adminId;
    private long teacherId;

    @BeforeEach
    void setUp() {
        RagContractFixture.cleanup(jdbcTemplate);
        operatorId = RagContractFixture.insertUser(jdbcTemplate, "quality_operator_", "OPERATOR");
        adminId = RagContractFixture.insertUser(jdbcTemplate, "quality_admin_", "ADMIN");
        teacherId = RagContractFixture.insertUser(jdbcTemplate, "quality_teacher_", "TEACHER");

        when(sessionTokenService.getSession(OPERATOR_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(operatorId, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(ADMIN_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(adminId, "ADMIN", "ACTIVE")));
        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
    }

    @AfterEach
    void tearDown() {
        RagContractFixture.cleanup(jdbcTemplate);
    }

    // ------------------------------------------------------------------ §9.1 低置信列表

    @Test
    @DisplayName("低置信列表：200 + records 字段透传 + 分页字段；query 参数完整转发（from/to/courseId/fallbackType/page/pageSize）")
    void listReturnsPageAndForwardsQuery() throws Exception {
        when(internalAiClient.lowConfidenceQueries(any())).thenReturn(new LowConfidenceQueryPageResult(
                List.of(new LowConfidenceQueryPageResult.Item(42L, "trace-q-1", 10001L, 20001L,
                        "a".repeat(64), "脱敏预览", new BigDecimal("0.1234"), "FAQ",
                        "2026-12-04T10:00:00+08:00")),
                2L, 5L, 11L, 3L));

        MvcResult result = mockMvc.perform(get(QUALITY_PATH + "/low-confidence")
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .param("from", FROM)
                        .param("to", TO)
                        .param("courseId", "20001")
                        .param("fallbackType", "FAQ")
                        .param("page", "2")
                        .param("pageSize", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(42))
                .andExpect(jsonPath("$.data.records[0].traceId").value("trace-q-1"))
                .andExpect(jsonPath("$.data.records[0].userId").value(10001))
                .andExpect(jsonPath("$.data.records[0].courseId").value(20001))
                .andExpect(jsonPath("$.data.records[0].queryPreview").value("脱敏预览"))
                .andExpect(jsonPath("$.data.records[0].topSimilarity").value(0.1234))
                .andExpect(jsonPath("$.data.records[0].fallbackType").value("FAQ"))
                .andExpect(jsonPath("$.data.records[0].createdAt").value("2026-12-04T10:00:00+08:00"))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.pageSize").value(5))
                .andExpect(jsonPath("$.data.total").value(11))
                .andExpect(jsonPath("$.data.totalPages").value(3))
                .andReturn();
        // 证据用接口回显（归档 docs/evidence/self-M3-backend-quality.md；按 UTF-8 原字节解码）
        System.out.println("[ECHO][public-quality-low-confidence] "
                + new String(result.getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8));

        ArgumentCaptor<LowConfidenceQueryCommand> captor =
                ArgumentCaptor.forClass(LowConfidenceQueryCommand.class);
        verify(internalAiClient).lowConfidenceQueries(captor.capture());
        assertThat(captor.getValue().from()).isEqualTo(FROM);
        assertThat(captor.getValue().to()).isEqualTo(TO);
        assertThat(captor.getValue().courseId()).isEqualTo(20001L);
        assertThat(captor.getValue().fallbackType()).isEqualTo(FallbackType.FAQ);
        assertThat(captor.getValue().page()).isEqualTo(2);
        assertThat(captor.getValue().pageSize()).isEqualTo(5);
    }

    @Test
    @DisplayName("低置信列表：缺省分页 page=1/pageSize=10，无筛选参数时命令为空筛选")
    void listDefaultsPagination() throws Exception {
        when(internalAiClient.lowConfidenceQueries(any())).thenReturn(
                new LowConfidenceQueryPageResult(List.of(), 1L, 10L, 0L, 0L));

        mockMvc.perform(get(QUALITY_PATH + "/low-confidence")
                        .header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(0))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0));

        ArgumentCaptor<LowConfidenceQueryCommand> captor =
                ArgumentCaptor.forClass(LowConfidenceQueryCommand.class);
        verify(internalAiClient).lowConfidenceQueries(captor.capture());
        assertThat(captor.getValue().from()).isNull();
        assertThat(captor.getValue().to()).isNull();
        assertThat(captor.getValue().courseId()).isNull();
        assertThat(captor.getValue().fallbackType()).isNull();
        assertThat(captor.getValue().page()).isEqualTo(1);
        assertThat(captor.getValue().pageSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("低置信列表参数错误：from/to/fallbackType/courseId 非法 → 400/1001；分页/深翻页 → 400/1002")
    void listRejectsInvalidParameters() throws Exception {
        assertBadRequest("/low-confidence", "from=2026-12-04", 1001);
        assertBadRequest("/low-confidence",
                "from=2026-12-04T10:00:00+08:00&to=2026-12-04T09:00:00+08:00", 1001);
        assertBadRequest("/low-confidence", "fallbackType=BOGUS", 1001);
        assertBadRequest("/low-confidence", "courseId=0", 1001);
        assertBadRequest("/low-confidence", "page=0", 1002);
        assertBadRequest("/low-confidence", "pageSize=101", 1002);
        assertBadRequest("/low-confidence", "page=101&pageSize=100", 1002);
        verify(internalAiClient, never()).lowConfidenceQueries(any());
    }

    // ------------------------------------------------------------------ §9.2 指标

    @Test
    @DisplayName("指标：200 + 6 字段 + note 口径；granularity 转发")
    void metricsReturnsFieldsAndNote() throws Exception {
        when(internalAiClient.qualityMetrics(any())).thenReturn(new QualityMetricsResult(
                100L, 7L, 0L, 3L, 1L, 120L,
                "fallbackCount=low_confidence_queries 区间计数；chatTotal 自进程启动累计"));

        MvcResult result = mockMvc.perform(get(QUALITY_PATH + "/metrics")
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN)
                        .param("from", FROM)
                        .param("to", TO)
                        .param("granularity", "hour"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.chatTotal").value(100))
                .andExpect(jsonPath("$.data.fallbackCount").value(7))
                .andExpect(jsonPath("$.data.noCitationCount").value(0))
                .andExpect(jsonPath("$.data.dashscopeFailureCount").value(3))
                .andExpect(jsonPath("$.data.circuitOpenCount").value(1))
                .andExpect(jsonPath("$.data.p95LatencyMs").value(120))
                .andExpect(jsonPath("$.data.note").isString())
                .andReturn();
        // 证据用接口回显（归档 docs/evidence/self-M3-backend-quality.md；按 UTF-8 原字节解码）
        System.out.println("[ECHO][public-quality-metrics] "
                + new String(result.getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8));

        ArgumentCaptor<QualityMetricsCommand> captor =
                ArgumentCaptor.forClass(QualityMetricsCommand.class);
        verify(internalAiClient).qualityMetrics(captor.capture());
        assertThat(captor.getValue().from()).isEqualTo(FROM);
        assertThat(captor.getValue().to()).isEqualTo(TO);
        assertThat(captor.getValue().granularity()).isEqualTo("hour");
    }

    @Test
    @DisplayName("指标：granularity 缺省 day 转发")
    void metricsDefaultsGranularityDay() throws Exception {
        when(internalAiClient.qualityMetrics(any())).thenReturn(new QualityMetricsResult(
                0L, 0L, 0L, 0L, 0L, 0L, "口径"));

        mockMvc.perform(get(QUALITY_PATH + "/metrics")
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("from", FROM)
                        .param("to", TO))
                .andExpect(status().isOk());

        ArgumentCaptor<QualityMetricsCommand> captor =
                ArgumentCaptor.forClass(QualityMetricsCommand.class);
        verify(internalAiClient).qualityMetrics(captor.capture());
        assertThat(captor.getValue().granularity()).isEqualTo("day");
    }

    @Test
    @DisplayName("指标参数错误：from/to 缺失或非法、granularity 非法 → 400/1001")
    void metricsRejectsInvalidParameters() throws Exception {
        assertBadRequest("/metrics", "to=" + TO, 1001);
        assertBadRequest("/metrics", "from=" + FROM, 1001);
        assertBadRequest("/metrics", "from=" + FROM + "&to=" + TO + "&granularity=week", 1001);
        assertBadRequest("/metrics",
                "from=2026-12-04T10:00:00+08:00&to=2026-12-04T09:00:00+08:00", 1001);
        verify(internalAiClient, never()).qualityMetrics(any());
    }

    // ------------------------------------------------------------------ 权限 / 内部错误

    @Test
    @DisplayName("权限：TEACHER 403/2002、未登录 401/2001（两个接口）")
    void qualityEndpointsRequireOperatorOrAdmin() throws Exception {
        mockMvc.perform(get(QUALITY_PATH + "/low-confidence")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
        mockMvc.perform(get(QUALITY_PATH + "/metrics")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .param("from", FROM).param("to", TO))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));

        mockMvc.perform(get(QUALITY_PATH + "/low-confidence"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
        mockMvc.perform(get(QUALITY_PATH + "/metrics").param("from", FROM).param("to", TO))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));

        verify(internalAiClient, never()).lowConfidenceQueries(any());
        verify(internalAiClient, never()).qualityMetrics(any());
    }

    @Test
    @DisplayName("内部不可用 → 503/7002；内部依赖超时 → 503/7003（不泄露内部细节）")
    void mapsInternalFailures() throws Exception {
        when(internalAiClient.lowConfidenceQueries(any())).thenThrow(
                AiServiceUnavailableException.networkFailure(
                        "GET /internal/v1/quality/low-confidence",
                        new java.net.ConnectException("Connection refused")));
        mockMvc.perform(get(QUALITY_PATH + "/low-confidence")
                        .header("Authorization", "Bearer " + OPERATOR_TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(7002));

        when(internalAiClient.qualityMetrics(any())).thenThrow(
                new AiServiceException(7003, 503, "t", "依赖服务超时"));
        mockMvc.perform(get(QUALITY_PATH + "/metrics")
                        .header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .param("from", FROM)
                        .param("to", TO))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(7003));
    }

    // ------------------------------------------------------------------ helpers

    private void assertBadRequest(String suffix, String rawQuery, int expectedCode) throws Exception {
        String[] params = rawQuery.split("&");
        var request = get(QUALITY_PATH + suffix)
                .header("Authorization", "Bearer " + OPERATOR_TOKEN);
        for (String param : params) {
            int index = param.indexOf('=');
            request = request.param(param.substring(0, index), param.substring(index + 1));
        }
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(expectedCode));
    }
}
