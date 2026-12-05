package com.campuslearn.security;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.FaqCreatedResult;
import com.campuslearn.ai.dto.FaqPageResult;
import com.campuslearn.ai.dto.LowConfidenceQueryPageResult;
import com.campuslearn.ai.dto.QualityMetricsResult;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.recommend.service.RecommendEventService;
import com.campuslearn.recommend.service.RecommendService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M4 T4.4 新接口限流回归（{@code docs/spec/M4-hardening.md} §5.2）。
 *
 * <p>覆盖 M2/M3 新增接口的真实限流链路（真实安全链 + 真实 {@link com.campuslearn.common.ratelimit.RateLimitService}
 * + 真实 Redis Lua 令牌桶），通过 {@code @TestPropertySource} 把阈值压到 1–3 次/窗口以便快速触发 429：
 * <ul>
 *   <li>{@code GET /api/v1/recommendations}：推荐列表 2 次/分钟/用户；第 3 次 429/6001；</li>
 *   <li>{@code POST /api/v1/recommendations/events}：埋点 2 次/分钟/用户；第 3 次 429/6001；</li>
 *   <li>{@code GET /admin/ai/quality/low-confidence|metrics}：读 3 次/分钟/用户；第 4 次 429/6001；</li>
 *   <li>{@code GET /admin/ai/faq}：读 3 次/分钟/用户（较宽）；第 4 次 429/6001；</li>
 *   <li>{@code POST /admin/ai/faq}：写 1 次/分钟/用户（更严），第 2 次 429/6001 —— 证明「读宽写严」；</li>
 *   <li>429 响应头 Retry-After / X-RateLimit-Limit / X-RateLimit-Remaining / X-RateLimit-Reset 齐备；</li>
 *   <li>正常请求不携带 Retry-After；Redis key 按 userId 隔离（可配置 key 口径见 {@code RateLimitService}）；</li>
 *   <li>被限流的请求不再触达业务 Service（mock 调用计数不增长）。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        // 收紧阈值以便在单测内快速触发 429；窗口/阈值均可由同名前缀配置覆盖（生产默认 120/120/120/30）
        "app.rate-limit.recommend.list-per-minute=2",
        "app.rate-limit.recommend.events-per-minute=2",
        "app.rate-limit.recommend.window-seconds=60",
        "app.rate-limit.admin-ai.read-per-minute=3",
        "app.rate-limit.admin-ai.window-seconds=60",
        "app.rate-limit.admin-writes-per-minute=1"
})
class M4RateLimitApiTest {

    private static final String RECOMMEND_PATH = "/api/v1/recommendations";
    private static final String EVENTS_PATH = "/api/v1/recommendations/events";
    private static final String QUALITY_LOW_CONFIDENCE_PATH = "/api/v1/admin/ai/quality/low-confidence";
    private static final String QUALITY_METRICS_PATH = "/api/v1/admin/ai/quality/metrics";
    private static final String FAQ_PATH = "/api/v1/admin/ai/faq";

    /**
     * 每次测试类运行使用互不相同的 userId 段（限流 key 按 userId 命名）：避免同一 Redis db 上
     * 与其他并行构建/重复运行互相挤占令牌桶，保证测试可重复。
     */
    private static final long RUN_BASE = 9_200_000L
            + Math.floorMod(java.util.UUID.randomUUID().getLeastSignificantBits(), 1_000_000L) * 10L;

    private static final long LIST_USER_ID = RUN_BASE + 1L;
    private static final long LIST_OTHER_USER_ID = RUN_BASE + 2L;
    private static final long EVENTS_USER_ID = RUN_BASE + 3L;
    private static final long QUALITY_LOW_USER_ID = RUN_BASE + 4L;
    private static final long QUALITY_METRICS_USER_ID = RUN_BASE + 5L;
    private static final long FAQ_LIST_USER_ID = RUN_BASE + 6L;
    private static final long FAQ_WRITE_USER_ID = RUN_BASE + 7L;

    private static final String LIST_TOKEN = "rl-list-token";
    private static final String LIST_OTHER_TOKEN = "rl-list-other-token";
    private static final String EVENTS_TOKEN = "rl-events-token";
    private static final String QUALITY_LOW_TOKEN = "rl-quality-low-token";
    private static final String QUALITY_METRICS_TOKEN = "rl-quality-metrics-token";
    private static final String FAQ_LIST_TOKEN = "rl-faq-list-token";
    private static final String FAQ_WRITE_TOKEN = "rl-faq-write-token";

    private static final String FROM = "2026-12-01T00:00:00+08:00";
    private static final String TO = "2026-12-05T00:00:00+08:00";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private InternalAiClient internalAiClient;
    @MockBean
    private RecommendService recommendService;
    @MockBean
    private RecommendEventService recommendEventService;

    @BeforeEach
    void setUp() {
        when(sessionTokenService.getSession(LIST_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(LIST_USER_ID, "STUDENT", "ACTIVE")));
        when(sessionTokenService.getSession(LIST_OTHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(LIST_OTHER_USER_ID, "STUDENT", "ACTIVE")));
        when(sessionTokenService.getSession(EVENTS_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(EVENTS_USER_ID, "STUDENT", "ACTIVE")));
        when(sessionTokenService.getSession(QUALITY_LOW_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(QUALITY_LOW_USER_ID, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(QUALITY_METRICS_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(QUALITY_METRICS_USER_ID, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(FAQ_LIST_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(FAQ_LIST_USER_ID, "OPERATOR", "ACTIVE")));
        when(sessionTokenService.getSession(FAQ_WRITE_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(FAQ_WRITE_USER_ID, "ADMIN", "ACTIVE")));

        when(internalAiClient.lowConfidenceQueries(any())).thenReturn(
                new LowConfidenceQueryPageResult(List.of(), 1L, 10L, 0L, 0L));
        when(internalAiClient.qualityMetrics(any())).thenReturn(
                new QualityMetricsResult(0L, 0L, 0L, 0L, 0L, 0L, "test"));
        when(internalAiClient.listFaqPage(any(), any(), anyInt(), anyInt())).thenReturn(
                new FaqPageResult(List.of(), 1L, 10L, 0L, 0L));
        when(internalAiClient.createFaq(any())).thenReturn(
                new FaqCreatedResult(1L, true, "2026-12-05T00:00:00+08:00"));
        cleanRateLimitKeys();
    }

    @AfterEach
    void tearDown() {
        cleanRateLimitKeys();
    }

    // ------------------------------------------------------------------ 推荐列表

    @Test
    @DisplayName("推荐列表：2 次/分钟/用户内正常 200，第 3 次 429/6001 + 限流响应头；被限流不触达 Service")
    void recommendListShouldReturn429AfterConfiguredLimit() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get(RECOMMEND_PATH).param("scene", "HOME")
                            .header("Authorization", "Bearer " + LIST_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(header().doesNotExist("Retry-After"));
        }

        assertRateLimited(mockMvc.perform(get(RECOMMEND_PATH).param("scene", "HOME")
                .header("Authorization", "Bearer " + LIST_TOKEN)), 2);

        // 限流判在 Service 之前：成功 2 次后第 3 次不再触达 RecommendService
        org.assertj.core.api.Assertions.assertThat(
                        org.mockito.Mockito.mockingDetails(recommendService).getInvocations().size())
                .isEqualTo(2);
        // key 按 userId 隔离、窗口由配置决定（60s）
        assertRedisKeyExistsWithTtl("rate:recommend:list:" + LIST_USER_ID, 60);
    }

    @Test
    @DisplayName("推荐列表：不同用户独立计数（同一窗口内用户 B 不受用户 A 已用满影响）")
    void recommendListShouldIsolateLimitPerUser() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get(RECOMMEND_PATH).param("scene", "HOME")
                            .header("Authorization", "Bearer " + LIST_TOKEN))
                    .andExpect(status().isOk());
        }
        assertRateLimited(mockMvc.perform(get(RECOMMEND_PATH).param("scene", "HOME")
                .header("Authorization", "Bearer " + LIST_TOKEN)), 2);

        mockMvc.perform(get(RECOMMEND_PATH).param("scene", "HOME")
                        .header("Authorization", "Bearer " + LIST_OTHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    // ------------------------------------------------------------------ 埋点

    @Test
    @DisplayName("埋点上报：2 次/分钟/用户内正常 200，第 3 次 429/6001；被限流不触达 Service")
    void recommendEventsShouldReturn429AfterConfiguredLimit() throws Exception {
        String body = "{\"events\":[{\"eventId\":\"rl-evt-1\",\"courseId\":1,"
                + "\"event\":\"EXPOSURE\",\"scene\":\"HOME\"}]}";
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post(EVENTS_PATH)
                            .header("Authorization", "Bearer " + EVENTS_TOKEN)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        assertRateLimited(mockMvc.perform(post(EVENTS_PATH)
                .header("Authorization", "Bearer " + EVENTS_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)), 2);

        org.assertj.core.api.Assertions.assertThat(
                        org.mockito.Mockito.mockingDetails(recommendEventService).getInvocations().size())
                .isEqualTo(2);
        assertRedisKeyExistsWithTtl("rate:recommend:events:" + EVENTS_USER_ID, 60);
    }

    // ------------------------------------------------------------------ 质量台读

    @Test
    @DisplayName("质量台低置信列表：读 3 次/分钟/用户内正常，第 4 次 429/6001（读阈值较宽）")
    void qualityLowConfidenceShouldReturn429AfterConfiguredReadLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get(QUALITY_LOW_CONFIDENCE_PATH)
                            .header("Authorization", "Bearer " + QUALITY_LOW_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        assertRateLimited(mockMvc.perform(get(QUALITY_LOW_CONFIDENCE_PATH)
                .header("Authorization", "Bearer " + QUALITY_LOW_TOKEN)), 3);
        assertRedisKeyExistsWithTtl("rate:admin-ai:read:" + QUALITY_LOW_USER_ID, 60);
    }

    @Test
    @DisplayName("质量台指标：读 3 次/分钟/用户内正常，第 4 次 429/6001")
    void qualityMetricsShouldReturn429AfterConfiguredReadLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get(QUALITY_METRICS_PATH)
                            .param("from", FROM).param("to", TO)
                            .header("Authorization", "Bearer " + QUALITY_METRICS_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        assertRateLimited(mockMvc.perform(get(QUALITY_METRICS_PATH)
                .param("from", FROM).param("to", TO)
                .header("Authorization", "Bearer " + QUALITY_METRICS_TOKEN)), 3);
    }

    // ------------------------------------------------------------------ FAQ 读 / 写

    @Test
    @DisplayName("FAQ 列表：读 3 次/分钟/用户内正常，第 4 次 429/6001")
    void faqListShouldReturn429AfterConfiguredReadLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get(FAQ_PATH)
                            .header("Authorization", "Bearer " + FAQ_LIST_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        assertRateLimited(mockMvc.perform(get(FAQ_PATH)
                .header("Authorization", "Bearer " + FAQ_LIST_TOKEN)), 3);
    }

    @Test
    @DisplayName("FAQ 新增：管理端写 1 次/分钟/用户（比读更严），第 2 次 429/6001")
    void faqCreateShouldUseStricterAdminWriteLimit() throws Exception {
        String body = "{\"question\":\"限流FAQ问题\",\"answer\":\"限流FAQ回答\"}";
        mockMvc.perform(post(FAQ_PATH)
                        .header("Authorization", "Bearer " + FAQ_WRITE_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(0));

        // 写阈值 1 次/分钟 < 读阈值 3 次/分钟：写第 2 次立即 429
        assertRateLimited(mockMvc.perform(post(FAQ_PATH)
                .header("Authorization", "Bearer " + FAQ_WRITE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)), 1);
        assertRedisKeyExistsWithTtl("rate:admin:" + FAQ_WRITE_USER_ID, 60);
    }

    // ------------------------------------------------------------------ helpers

    private static void assertRateLimited(ResultActions actions, int expectedLimit) throws Exception {
        actions.andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(6001))
                .andExpect(jsonPath("$.message", containsString("频繁")))
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Limit", String.valueOf(expectedLimit)))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(header().exists("X-RateLimit-Reset"));
    }

    private void assertRedisKeyExistsWithTtl(String key, long maxTtlSeconds) {
        Boolean exists = stringRedisTemplate.hasKey(key);
        org.assertj.core.api.Assertions.assertThat(exists).as("rate limit key %s exists", key).isTrue();
        Long ttl = stringRedisTemplate.getExpire(key);
        org.assertj.core.api.Assertions.assertThat(ttl)
                .as("rate limit key %s TTL within configured window", key)
                .isNotNull().isPositive().isLessThanOrEqualTo(maxTtlSeconds);
    }

    private void cleanRateLimitKeys() {
        stringRedisTemplate.delete(List.of(
                "rate:recommend:list:" + LIST_USER_ID,
                "rate:recommend:list:" + LIST_OTHER_USER_ID,
                "rate:recommend:events:" + EVENTS_USER_ID,
                "rate:admin-ai:read:" + QUALITY_LOW_USER_ID,
                "rate:admin-ai:read:" + QUALITY_METRICS_USER_ID,
                "rate:admin-ai:read:" + FAQ_LIST_USER_ID,
                // 管理端写 key 以用户维度命名
                "rate:admin:" + FAQ_WRITE_USER_ID));
    }
}

