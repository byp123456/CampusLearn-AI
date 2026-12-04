package com.campuslearn.ai.quality;

import com.campuslearn.ai.chat.AiChatMetrics;
import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.RagTestBase;
import com.campuslearn.ai.support.SignedMockMvc;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M3 T3.7 内部质量台接口契约测试（{@code Implements.md} v1.5.1 §11.9.1/§11.9.2）：
 * 真实内部签名过滤器 + 真实 Redis nonce + 真实 PG test 库（禁止 H2/外网；RED-05）。
 *
 * <p>覆盖：低置信列表分页/排序/筛选（courseId/fallbackType/from/to）、字段与 ISO-8601 口径、
 * 参数 1001/分页 1002、签名 2010、指标 6 字段 + note 口径、计数器增量、熔断 OPEN 采样、p95。
 */
@AutoConfigureMockMvc
class QualityApiContractTest extends RagTestBase {

    private static final String LOW_CONFIDENCE_PATH = "/internal/v1/quality/low-confidence";
    private static final String METRICS_PATH = "/internal/v1/quality/metrics";
    private static final long COURSE_A = 20001L;
    private static final long COURSE_B = 20002L;
    private static final String TRACE_ID = "trace-quality-contract";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private MeterRegistry meterRegistry;
    @Autowired
    private AiChatMetrics aiChatMetrics;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    // ------------------------------------------------------------------ §11.9.1 低置信列表

    @Test
    @DisplayName("列表 200：字段按 §11.9.1（id/traceId/userId/courseId/queryHash/queryPreview/topSimilarity/fallbackType/createdAt）+ id DESC 稳定分页")
    void listReturnsContractFieldsAndDescOrder() throws Exception {
        LocalDateTime now = LocalDateTime.now(com.campuslearn.ai.common.time.IsoTimes.ZONE_SHANGHAI);
        insertLowConfidence(1L, COURSE_A, FallbackType.FAQ, "0.1200", now.minusMinutes(3));
        insertLowConfidence(2L, COURSE_A, FallbackType.NONE, "0.2000", now.minusMinutes(2));
        insertLowConfidence(3L, COURSE_A, FallbackType.FAQ, "0.3000", now.minusMinutes(1));

        MvcResult result = mockMvc.perform(SignedMockMvc.signedGet(signProperties, LOW_CONFIDENCE_PATH,
                        "page=1&pageSize=2", TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.records.length()").value(2))
                // 最新一条 id 最大：id DESC 稳定排序
                .andExpect(jsonPath("$.data.records[0].traceId").value("trace-quality-3"))
                .andExpect(jsonPath("$.data.records[1].traceId").value("trace-quality-2"))
                .andExpect(jsonPath("$.data.records[0].userId").value(10003))
                .andExpect(jsonPath("$.data.records[0].courseId").value(COURSE_A))
                .andExpect(jsonPath("$.data.records[0].queryHash").value(matchesPattern("[0-9a-f]{64}")))
                .andExpect(jsonPath("$.data.records[0].queryPreview").value("脱敏问题预览-3"))
                .andExpect(jsonPath("$.data.records[0].topSimilarity").value(0.3))
                .andExpect(jsonPath("$.data.records[0].fallbackType").value("FAQ"))
                .andExpect(jsonPath("$.data.records[0].createdAt").value(endsWith("+08:00")))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(2))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andReturn();

        // 契约 §11.9.1：topSimilarity 保留 4 位小数（BigDecimal 原样序列化）
        assertTrue(result.getResponse().getContentAsString().contains("\"topSimilarity\":0.3000"),
                "topSimilarity 必须为 4 位小数原始值，实际=" + result.getResponse().getContentAsString());
        // 证据用接口回显（归档 docs/evidence/self-M3-backend-quality.md；按 UTF-8 原字节解码，避免 Mock 响应默认编码截断中文）
        System.out.println("[ECHO][internal-quality-low-confidence] "
                + new String(result.getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("列表筛选：from/to 闭区间 + courseId + fallbackType 组合过滤，total 与 records 一致")
    void listFiltersByRangeCourseAndFallbackType() throws Exception {
        LocalDateTime now = LocalDateTime.now(com.campuslearn.ai.common.time.IsoTimes.ZONE_SHANGHAI);
        insertLowConfidence(11L, COURSE_A, FallbackType.FAQ, "0.1000", now.minusMinutes(120));
        insertLowConfidence(12L, COURSE_A, FallbackType.NONE, "0.2000", now.minusMinutes(60));
        insertLowConfidence(13L, COURSE_B, FallbackType.FAQ, "0.3000", now.minusMinutes(5));

        String range = "from=" + utcIso(now.minusMinutes(90)) + "&to=" + utcIso(now.minusMinutes(1));
        mockMvc.perform(SignedMockMvc.signedGet(signProperties, LOW_CONFIDENCE_PATH, range, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].traceId").value("trace-quality-13"))
                .andExpect(jsonPath("$.data.records[1].traceId").value("trace-quality-12"));

        mockMvc.perform(SignedMockMvc.signedGet(signProperties, LOW_CONFIDENCE_PATH,
                        "courseId=" + COURSE_A, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));

        mockMvc.perform(SignedMockMvc.signedGet(signProperties, LOW_CONFIDENCE_PATH,
                        "courseId=" + COURSE_A + "&fallbackType=NONE", TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].traceId").value("trace-quality-12"));

        mockMvc.perform(SignedMockMvc.signedGet(signProperties, LOW_CONFIDENCE_PATH,
                        "fallbackType=FAQ", TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));
    }

    @Test
    @DisplayName("列表参数非法 → 400 + 1001（page/pageSize/courseId/fallbackType/from/to/from>to）")
    void listInvalidParametersReturn1001() throws Exception {
        assertBadRequest(LOW_CONFIDENCE_PATH, "page=0");
        assertBadRequest(LOW_CONFIDENCE_PATH, "pageSize=0");
        assertBadRequest(LOW_CONFIDENCE_PATH, "pageSize=101");
        assertBadRequest(LOW_CONFIDENCE_PATH, "courseId=0");
        assertBadRequest(LOW_CONFIDENCE_PATH, "fallbackType=BOGUS");
        assertBadRequest(LOW_CONFIDENCE_PATH, "from=2026-12-04");
        assertBadRequest(LOW_CONFIDENCE_PATH,
                "from=2026-12-04T10:00:00Z&to=2026-12-04T09:00:00Z");
    }

    @Test
    @DisplayName("深翻页 page*pageSize>10000 → 400 + 1002（§1.5/§11.9.1）")
    void listDeepPaginationReturns1002() throws Exception {
        mockMvc.perform(SignedMockMvc.signedGet(signProperties, LOW_CONFIDENCE_PATH,
                        "page=101&pageSize=100", TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    @DisplayName("未签名请求 → 401 + 2010（内部接口 §2 强制签名）")
    void unsignedRequestReturns2010() throws Exception {
        mockMvc.perform(get(LOW_CONFIDENCE_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------ §11.9.2 指标

    @Test
    @DisplayName("指标 200：6 字段 + note 口径；fallbackCount 区间计数、计数器增量、熔断 OPEN 采样、p95 可读")
    void metricsReturnsHonestCaliber() throws Exception {
        LocalDateTime now = LocalDateTime.now(com.campuslearn.ai.common.time.IsoTimes.ZONE_SHANGHAI);
        insertLowConfidence(21L, COURSE_A, FallbackType.FAQ, "0.1000", now.minusMinutes(5));
        insertLowConfidence(22L, COURSE_B, FallbackType.NONE, "0.2000", now.minusMinutes(3));
        insertLowConfidence(23L, COURSE_A, FallbackType.FAQ, "0.3000", now.minusMinutes(120));

        long chatTotalBefore = counterValue(AiChatMetrics.CHAT_TOTAL_COUNTER);
        long failureBefore = counterValue(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER);
        aiChatMetrics.recordChat();
        aiChatMetrics.recordChat();
        aiChatMetrics.recordChat();
        aiChatMetrics.recordChat();
        aiChatMetrics.recordDashscopeFailure();
        aiChatMetrics.recordDashscopeFailure();
        aiChatMetrics.recordDashscopeFailure();
        for (int i = 0; i < 20; i++) {
            aiChatMetrics.recordLatency(100_000_000L); // 100ms
        }
        circuitBreakerRegistry.circuitBreaker("dashscope-chat").transitionToOpenState();
        try {
            String query = "from=" + utcIso(now.minusMinutes(10)) + "&to=" + utcIso(now.plusMinutes(10))
                    + "&granularity=hour";
            MvcResult result = mockMvc.perform(
                            SignedMockMvc.signedGet(signProperties, METRICS_PATH, query, TRACE_ID + "-metrics"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Trace-Id", TRACE_ID + "-metrics"))
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data.chatTotal").value((int) (chatTotalBefore + 4)))
                    .andExpect(jsonPath("$.data.fallbackCount").value(2))
                    .andExpect(jsonPath("$.data.noCitationCount").value(0))
                    .andExpect(jsonPath("$.data.dashscopeFailureCount").value((int) (failureBefore + 3)))
                    .andExpect(jsonPath("$.data.circuitOpenCount").value(
                            org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                    .andExpect(jsonPath("$.data.p95LatencyMs").value(
                            // 客户端分位为指数直方图近似值（100ms 记录 → 桶边界 ≈96ms），只断言量级
                            org.hamcrest.Matchers.greaterThanOrEqualTo(90)))
                    .andExpect(jsonPath("$.data.note").value(
                            org.hamcrest.Matchers.allOf(
                                    org.hamcrest.Matchers.containsString("low_confidence_queries"),
                                    org.hamcrest.Matchers.containsString("自进程启动累计"),
                                    org.hamcrest.Matchers.containsString("noCitationCount 恒为 0"),
                                    org.hamcrest.Matchers.containsString("granularity=hour"))))
                    .andReturn();
            // 证据用接口回显（归档 docs/evidence/self-M3-backend-quality.md；按 UTF-8 原字节解码）
            System.out.println("[ECHO][internal-quality-metrics] "
                    + new String(result.getResponse().getContentAsByteArray(),
                    java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            circuitBreakerRegistry.circuitBreaker("dashscope-chat").reset();
        }
    }

    @Test
    @DisplayName("指标参数非法 → 400 + 1001（from/to 必填、from≤to、granularity 仅 hour/day、时区偏移）")
    void metricsInvalidParametersReturn1001() throws Exception {
        assertBadRequest(METRICS_PATH, "to=2026-12-04T10:00:00Z");
        assertBadRequest(METRICS_PATH, "from=2026-12-04T10:00:00Z");
        assertBadRequest(METRICS_PATH, "from=2026-12-04T10:00:00Z&to=2026-12-04T09:00:00Z");
        assertBadRequest(METRICS_PATH,
                "from=2026-12-04T00:00:00Z&to=2026-12-04T10:00:00Z&granularity=week");
        assertBadRequest(METRICS_PATH, "from=2026-12-04&to=2026-12-05");
    }

    @Test
    @DisplayName("指标未签名请求 → 401 + 2010")
    void metricsUnsignedRequestReturns2010() throws Exception {
        mockMvc.perform(get(METRICS_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    // ------------------------------------------------------------------ helpers

    private void insertLowConfidence(long seed, Long courseId, FallbackType fallbackType,
                                     String similarity, LocalDateTime createdAt) {
        String traceId = "trace-quality-" + seed;
        jdbcTemplate.update("""
                INSERT INTO low_confidence_queries
                    (trace_id, user_id, course_id, query_hash, query_preview, top_similarity,
                     fallback_type, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                traceId, 10000L + seed, courseId, RagDataFixtures.contentHash(seed),
                "脱敏问题预览-" + seed, new BigDecimal(similarity), fallbackType.name(), createdAt);
    }

    private void assertBadRequest(String path, String rawQuery) throws Exception {
        mockMvc.perform(SignedMockMvc.signedGet(signProperties, path, rawQuery, TRACE_ID + "-bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    private long counterValue(String meterName) {
        Counter counter = meterRegistry.find(meterName).counter();
        return counter == null ? 0L : (long) counter.count();
    }

    /** 上海时区 LocalDateTime → 带 UTC 偏移的 ISO-8601 字符串（避免 query 中出现需转义的 '+'）。 */
    private static String utcIso(LocalDateTime shanghaiLocal) {
        return shanghaiLocal.atZone(com.campuslearn.ai.common.time.IsoTimes.ZONE_SHANGHAI)
                .withZoneSameInstant(ZoneOffset.UTC)
                .toOffsetDateTime()
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
