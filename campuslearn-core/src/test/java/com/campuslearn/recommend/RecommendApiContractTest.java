package com.campuslearn.recommend;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.RecommendRerankResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.course.api.CourseRecommendApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.isOneOf;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 推荐 + 埋点公网 MockMvc 契约/集成测试（M3 T3.4/T3.5/T3.6；AC-M3-01~05；
 * G5 MAJ-01 修复轮：解释异步缓存语义）。
 *
 * <p>真实安全链（关闭 test profile permitAll）+ 真实 MySQL（users/courses/learning_enrollments/
 * user_learning_profiles/recommend_events）+ 真实 Redis（解释缓存，database=1）；
 * 内部 AI 客户端以 Mock 隔离（不依赖 ai-service）。覆盖：
 * <ul>
 *   <li><b>首次请求不等待 AI（&lt;1s）且 explainAvailable=false/fallback=false</b>；</li>
 *   <li>后台异步重排成功后，<b>同参数第二次请求命中缓存 explainAvailable=true/explainText 非空</b>；</li>
 *   <li>AI 异常/慢调用不阻塞主响应、不 5xx；缓存 key 按场景隔离；</li>
 *   <li>规则口径（冷启动/行为相似/排除/limit/鉴权）与埋点幂等仍不变。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        // 测试收紧异步预算/防抖，缩短降级用例等待时间（真实默认 3000ms/10s 由配置单测锁定）
        "app.ai.recommend.async-budget-ms=1000",
        "app.ai.recommend.dedupe-seconds=2",
        "app.ai.recommend.explain-cache-ttl-seconds=60"
})
class RecommendApiContractTest {

    private static final String TOKEN = "m3-rec-student-token";
    private static final String AUTH = "Bearer " + TOKEN;
    private static final String RECOMMEND_PATH = "/api/v1/recommendations";
    private static final String EVENTS_PATH = "/api/v1/recommendations/events";
    private static final String CACHE_KEY_PATTERN = "recommend:explain:*";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    @Qualifier(com.campuslearn.ai.config.RecommendRerankConfig.CIRCUIT_BREAKER_NAME)
    private io.github.resilience4j.circuitbreaker.CircuitBreaker recommendCircuitBreaker;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private InternalAiClient internalAiClient;

    private long studentId;
    private long teacherId;
    private long taggedCourseId;
    private long hotCourseId;
    private long similarCourseId;
    private String suffix;

    /**
     * 稳定的 AI 客户端行为桩：<b>只在 setUp 注册一次 {@code thenAnswer}</b>，用例通过重置本引用切换行为，
     * 避免在测试方法内对共享 {@code @MockBean} 重复 stubbing（异步任务线程并发调用 mock 时存在竞态）。
     */
    private final java.util.concurrent.atomic.AtomicReference<RerankBehavior> rerankBehavior =
            new java.util.concurrent.atomic.AtomicReference<>();

    @FunctionalInterface
    private interface RerankBehavior {
        RecommendRerankResult answer(com.campuslearn.ai.dto.RecommendRerankCommand command) throws Exception;
    }

    @BeforeEach
    void setUp() throws Exception {
        cleanUp();
        cleanExplainCache();
        recommendCircuitBreaker.reset();
        // G4-01（M4 T4.9）：UUID 唯一后缀（原 nanoTime 末位可能撞 users.uk_users_username）
        suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        studentId = insertUser("m3rec_stu_" + suffix, "软件工程", "[\"java\",\"spring\"]");
        teacherId = insertUser("m3rec_tea_" + suffix, null, null);

        taggedCourseId = insertCourse("M3REC_Java标签课_" + suffix, "backend", "软件工程",
                "[\"java\",\"spring\"]", 9_900_000);
        hotCourseId = insertCourse("M3REC_Python热门课_" + suffix, "backend", "软件工程",
                "[\"python\"]", 9_950_000);
        similarCourseId = insertCourse("M3REC_相似Java课_" + suffix, "backend", "软件工程",
                "[\"java\"]", 9_700_000);

        when(sessionTokenService.getSession(TOKEN))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
        // 默认：ai-service 重排兜底（无解释）——各用例通过 rerankBehavior 切换
        rerankBehavior.set(command -> new RecommendRerankResult(List.of(), null, true));
        when(internalAiClient.recommendRerank(any())).thenAnswer(invocation ->
                rerankBehavior.get().answer(invocation.getArgument(0)));
        // 预热：MockMvc/MyBatis/Hikari/Redis 首次调用初始化成本不计入被测首请求延迟
        mockMvc.perform(recommendRequest("HOME", null, 10)).andExpect(status().isOk());
    }

    @AfterEach
    void tearDown() {
        cleanUp();
        cleanExplainCache();
    }

    // ------------------------------------------------------------------ GET /recommendations（规则口径）

    @Test
    @DisplayName("AC-M3-01 冷启动 HOME：200 + 标签命中优先 + 字段齐全 + 首次解释未就绪（<1s/fallback=false）")
    void homeColdStartReturnsTaggedCourses() throws Exception {
        long startNanos = System.nanoTime();
        MvcResult result = mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "HOME")
                        .param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items.length()").value(lessThanOrEqualTo(5)))
                .andExpect(jsonPath("$.data.items[0].courseId").value(taggedCourseId))
                .andExpect(jsonPath("$.data.items[0].reasonType").value("RULE_TAG"))
                .andExpect(jsonPath("$.data.items[0].reason").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].title").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].priceCent").isNumber())
                .andExpect(jsonPath("$.data.items[0].score").isNumber())
                .andExpect(jsonPath("$.data.explainAvailable").value(false))
                .andExpect(jsonPath("$.data.explainText").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andReturn();
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertThat(elapsedMs)
                .as("G5 MAJ-01：首次推荐不得等待 LLM，实际 %dms", elapsedMs)
                .isLessThan(1_000L);

        var body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        for (var item : body.path("data").path("items")) {
            double score = item.path("score").asDouble();
            assertThat(score).isBetween(0.0d, 1.0d);
            assertThat(item.path("reasonType").asText())
                    .isIn("RULE_TAG", "RULE_HOT", "SIMILAR_COURSE");
            assertThat(item.path("reason").asText()).isNotBlank();
        }
    }

    @Test
    @DisplayName("AC-M3-03 排除已开通：已购课程不出现在推荐中")
    void enrolledCourseExcluded() throws Exception {
        insertEnrollment(studentId, taggedCourseId);

        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "HOME")
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items[*].courseId", not(hasItem((int) taggedCourseId))));
    }

    @Test
    @DisplayName("COURSE_DETAIL：courseId 必填；当前课程被排除")
    void courseDetailRequiresCourseIdAndExcludesCurrent() throws Exception {
        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "COURSE_DETAIL"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "COURSE_DETAIL")
                        .param("courseId", String.valueOf(taggedCourseId))
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].courseId", not(hasItem((int) taggedCourseId))));
    }

    @Test
    @DisplayName("AC-M3-02 行为相似 LEARNING：有画像时返回 SIMILAR_COURSE/RULE_TAG 且相似课程优先")
    void learningSceneUsesLearningProfile() throws Exception {
        insertEnrollment(studentId, similarCourseId);
        insertProfile(studentId, "[" + similarCourseId + "]", "{\"java\":3}");

        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "LEARNING")
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items[*].courseId", not(hasItem((int) similarCourseId))))
                .andExpect(jsonPath("$.data.items[0].reasonType").value(isOneOf(
                        "SIMILAR_COURSE", "RULE_TAG")));
    }

    @Test
    @DisplayName("AC-M3-03 limit>10 收敛为 10（不 400）")
    void limitOverTenConverges() throws Exception {
        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "HOME")
                        .param("limit", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()", lessThanOrEqualTo(10)));
    }

    @Test
    @DisplayName("参数校验：非法 scene / limit<1 → 400 + 1001；匿名 → 401 + 2001")
    void invalidParametersAndAnonymous() throws Exception {
        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(get(RECOMMEND_PATH)
                        .header("Authorization", AUTH)
                        .param("scene", "HOME")
                        .param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(get(RECOMMEND_PATH).param("scene", "HOME"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    // ------------------------------------------------------------------ 解释异步缓存（G5 MAJ-01）

    @Test
    @DisplayName("G5 MAJ-01 解释异步缓存：首次 <1s/explainAvailable=false；异步成功后第二次命中 explainAvailable=true")
    void asyncExplainCacheAppliedOnSecondRequest() throws Exception {
        rerankBehavior.set(command -> {
            List<Long> ids = command.candidates().stream()
                    .map(com.campuslearn.ai.dto.RecommendRerankCommand.Candidate::courseId).toList();
            List<Long> reversed = new ArrayList<>(ids);
            java.util.Collections.reverse(reversed);
            Thread.sleep(300L); // 模拟真实模型延迟：主响应不得等待
            return new RecommendRerankResult(reversed, "按你的学习目标排序", false);
        });

        long startNanos = System.nanoTime();
        JsonNode first = recommend("HOME", null, 3);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertThat(elapsedMs)
                .as("G5 MAJ-01：LLM 慢（300ms）但主响应必须立即返回，实际 %dms", elapsedMs)
                .isLessThan(1_000L);
        assertThat(first.path("items").size()).isGreaterThan(1);
        assertThat(first.path("explainAvailable").asBoolean()).isFalse();
        assertThat(first.path("explainText").isNull()).isTrue();
        assertThat(first.path("fallback").asBoolean()).isFalse();
        long ruleFirstCourseId = first.path("items").get(0).path("courseId").asLong();
        long ruleLastCourseId = first.path("items").get(first.path("items").size() - 1)
                .path("courseId").asLong();

        JsonNode cached = awaitExplain("HOME", null, 3, 4_000L);
        assertThat(cached.path("explainAvailable").asBoolean()).isTrue();
        assertThat(cached.path("explainText").asText()).isEqualTo("按你的学习目标排序");
        assertThat(cached.path("fallback").asBoolean()).isFalse();
        // 缓存 ranking 已应用：规则最后一名被重排到第一
        assertThat(cached.path("items").get(0).path("courseId").asLong()).isEqualTo(ruleLastCourseId);
        assertThat(cached.path("items").get(cached.path("items").size() - 1).path("courseId").asLong())
                .isEqualTo(ruleFirstCourseId);

        // 第二次请求之后再次请求：命中缓存，explainAvailable=true 且响应快
        long hitStart = System.nanoTime();
        JsonNode hit = recommend("HOME", null, 3);
        long hitElapsedMs = (System.nanoTime() - hitStart) / 1_000_000L;
        assertThat(hit.path("explainAvailable").asBoolean()).isTrue();
        assertThat(hitElapsedMs).as("缓存命中请求耗时 %dms", hitElapsedMs).isLessThan(1_000L);
    }

    @Test
    @DisplayName("G5 MAJ-01 缓存 key 按场景/courseId 隔离：不同 scene 首次请求不命中其他场景缓存")
    void explainCacheKeyIsolatedByScene() throws Exception {
        rerankBehavior.set(command -> {
            List<Long> ids = command.candidates().stream()
                    .map(com.campuslearn.ai.dto.RecommendRerankCommand.Candidate::courseId).toList();
            Thread.sleep(300L);
            return new RecommendRerankResult(ids, "HOME 场景解释", false);
        });

        recommend("HOME", null, 3);
        JsonNode homeCached = awaitExplain("HOME", null, 3, 4_000L);
        assertThat(homeCached.path("explainAvailable").asBoolean()).isTrue();

        long detailCourseId = homeCached.path("items").get(0).path("courseId").asLong();
        JsonNode detailFirst = recommend("COURSE_DETAIL", detailCourseId, 3);
        assertThat(detailFirst.path("explainAvailable").asBoolean())
                .as("不同 scene/courseId 首次请求不得复用 HOME 缓存")
                .isFalse();
    }

    @Test
    @DisplayName("AC-M3-04 ai-service 异常：主响应 200 + 规则结果 + explainAvailable=false（不 5xx、不阻塞）")
    void rerankExceptionDegrades() throws Exception {
        rerankBehavior.set(command -> {
            throw new AiServiceException(7002, 503, "trace", "mock");
        });

        long startNanos = System.nanoTime();
        JsonNode first = recommend("HOME", null, 5);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertThat(elapsedMs).as("AI 异常不影响主响应耗时，实际 %dms", elapsedMs).isLessThan(1_000L);
        assertThat(first.path("items").size()).isGreaterThan(0);
        assertThat(first.path("items").get(0).path("courseId").asLong()).isEqualTo(taggedCourseId);
        assertThat(first.path("explainAvailable").asBoolean()).isFalse();
        assertThat(first.path("explainText").isNull()).isTrue();
        assertThat(first.path("fallback").asBoolean()).isFalse();

        // 异步失败不写缓存：稍后再次请求仍为规则结果 + 200（不 5xx）
        Thread.sleep(300L);
        JsonNode second = recommend("HOME", null, 5);
        assertThat(second.path("explainAvailable").asBoolean()).isFalse();
        assertThat(second.path("items").size()).isGreaterThan(0);
    }

    @Test
    @DisplayName("AC-M3-04 ai-service 慢（>异步预算）：首次快速返回，解释保持不可用且不 5xx")
    void slowAiDoesNotBlockMainResponse() throws Exception {
        rerankBehavior.set(command -> {
            // 略超测试异步预算 1000ms：触发后台超时（不计入缓存），且不长期占用后台线程
            Thread.sleep(1_100L);
            return new RecommendRerankResult(List.of(taggedCourseId), "迟到的解释", false);
        });

        long startNanos = System.nanoTime();
        JsonNode first = recommend("HOME", null, 5);
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertThat(elapsedMs)
                .as("G5 MAJ-01：AI 慢调用不得阻塞主响应，实际 %dms", elapsedMs)
                .isLessThan(1_000L);
        assertThat(first.path("items").size()).isGreaterThan(0);
        assertThat(first.path("explainAvailable").asBoolean()).isFalse();

        Thread.sleep(1_300L); // 超过测试异步预算 1000ms：超时不会写缓存
        JsonNode second = recommend("HOME", null, 5);
        assertThat(second.path("items").size()).isGreaterThan(0);
        assertThat(second.path("explainAvailable").asBoolean()).isFalse();
        assertThat(second.path("fallback").asBoolean()).isFalse();
    }

    // ------------------------------------------------------------------ POST /recommendations/events

    @Test
    @DisplayName("AC-M3-05 埋点：首次 accepted=2，重复提交 accepted=0/duplicated=2，DB 只落 2 条")
    void eventsIdempotent() throws Exception {
        String eventId1 = "m3rec-evt-a-" + suffix;
        String eventId2 = "m3rec-evt-b-" + suffix;
        String body = eventsBody(eventId1, eventId2);

        mockMvc.perform(post(EVENTS_PATH)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.ack").value(true))
                .andExpect(jsonPath("$.data.accepted").value(2))
                .andExpect(jsonPath("$.data.duplicated").value(0));

        mockMvc.perform(post(EVENTS_PATH)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ack").value(true))
                .andExpect(jsonPath("$.data.accepted").value(0))
                .andExpect(jsonPath("$.data.duplicated").value(2));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recommend_events WHERE event_id IN (?, ?)",
                Integer.class, eventId1, eventId2);
        assertThat(rows).isEqualTo(2);
    }

    @Test
    @DisplayName("AC-M3-05 埋点参数：单批>100 / 非法枚举 / 空 eventId / 匿名 → 400 或 401")
    void eventsValidation() throws Exception {
        StringBuilder tooMany = new StringBuilder("{\"events\":[");
        for (int i = 0; i < 101; i++) {
            if (i > 0) {
                tooMany.append(',');
            }
            tooMany.append("{\"eventId\":\"m3rec-bulk-").append(suffix).append('-').append(i)
                    .append("\",\"courseId\":").append(taggedCourseId)
                    .append(",\"event\":\"EXPOSURE\",\"scene\":\"HOME\",\"position\":1}");
        }
        tooMany.append("]}");

        mockMvc.perform(post(EVENTS_PATH)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tooMany.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(post(EVENTS_PATH)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"events\":[{\"eventId\":\"m3rec-bad-" + suffix
                                + "\",\"courseId\":" + taggedCourseId
                                + ",\"event\":\"SHOW\",\"scene\":\"HOME\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(post(EVENTS_PATH)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"events\":[{\"eventId\":\"  \",\"courseId\":" + taggedCourseId
                                + ",\"event\":\"EXPOSURE\",\"scene\":\"HOME\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(post(EVENTS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventsBody("m3rec-anon-" + suffix, "m3rec-anon2-" + suffix)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    @DisplayName("埋点：clientTs 超出 ±5 分钟仍记录（时间容忍不拒绝）")
    void eventsClientTsOutOfToleranceStillRecorded() throws Exception {
        String eventId = "m3rec-ts-" + suffix;
        String body = "{\"events\":[{\"eventId\":\"" + eventId + "\",\"courseId\":" + taggedCourseId
                + ",\"event\":\"DETAIL_VIEW\",\"scene\":\"COURSE_DETAIL\",\"position\":1,"
                + "\"clientTs\":\"2020-01-01T00:00:00+08:00\"}]}";

        mockMvc.perform(post(EVENTS_PATH)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accepted").value(1));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recommend_events WHERE event_id = ?", Integer.class, eventId);
        assertThat(rows).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private JsonNode recommend(String scene, Long courseId, int limit) throws Exception {
        MvcResult result = mockMvc.perform(recommendRequest(scene, courseId, limit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data");
    }

    /** 轮询同参数请求，直到解释缓存命中或超时；返回最后一次 data。 */
    private JsonNode awaitExplain(String scene, Long courseId, int limit, long timeoutMs) throws Exception {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        JsonNode last = recommend(scene, courseId, limit);
        while (!last.path("explainAvailable").asBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(100L);
            last = recommend(scene, courseId, limit);
        }
        return last;
    }

    private MockHttpServletRequestBuilder recommendRequest(String scene, Long courseId, int limit) {
        MockHttpServletRequestBuilder request = get(RECOMMEND_PATH)
                .header("Authorization", AUTH)
                .param("scene", scene)
                .param("limit", String.valueOf(limit));
        if (courseId != null) {
            request.param("courseId", String.valueOf(courseId));
        }
        return request;
    }

    private void cleanExplainCache() {
        Set<String> keys = stringRedisTemplate.keys(CACHE_KEY_PATTERN);
        if (keys != null && !keys.isEmpty()) {
            stringRedisTemplate.delete(keys);
        }
    }

    private void cleanUp() {
        jdbcTemplate.update("DELETE FROM recommend_events WHERE event_id LIKE 'm3rec-%'");
        jdbcTemplate.update("DELETE FROM learning_enrollments WHERE user_id "
                + "IN (SELECT id FROM users WHERE username LIKE 'm3rec\\_%')");
        jdbcTemplate.update("DELETE FROM user_learning_profiles WHERE user_id "
                + "IN (SELECT id FROM users WHERE username LIKE 'm3rec\\_%')");
        jdbcTemplate.update("DELETE FROM courses WHERE title LIKE 'M3REC\\_%'");
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE 'm3rec\\_%'");
    }

    private long insertUser(String username, String major, String interestTagsJson) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,major,interest_tags,status,version) "
                            + "VALUES (?,?,?,?, 'STUDENT',?,?,'ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
            statement.setString(5, major);
            statement.setString(6, interestTagsJson);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertCourse(String title, String category, String major, String tagsJson, int studentCount) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,cover_url,category,major,tags,difficulty,"
                            + "price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,?, 'BEGINNER',0,?,'ON_SHELF',?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "M3 推荐契约测试");
            statement.setString(3, "https://example.com/cover.png");
            statement.setString(4, category);
            statement.setString(5, major);
            statement.setString(6, tagsJson);
            statement.setInt(7, studentCount);
            statement.setLong(8, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertEnrollment(long userId, long courseId) {
        jdbcTemplate.update("INSERT IGNORE INTO learning_enrollments "
                        + "(user_id, course_id, entitlement_source, total_chapters, completed_chapters, "
                        + "progress_sum, progress_percent, status) VALUES (?,?, 'FREE', 0,0,0,0,'IN_PROGRESS')",
                userId, courseId);
    }

    private void insertProfile(long userId, String recentCourseIdsJson, String tagWeightsJson) {
        jdbcTemplate.update("INSERT INTO user_learning_profiles "
                        + "(user_id, recent_course_ids, tag_weights, total_study_seconds, completed_course_count) "
                        + "VALUES (?, ?, ?, 3600, 0) ON DUPLICATE KEY UPDATE recent_course_ids = VALUES(recent_course_ids), "
                        + "tag_weights = VALUES(tag_weights)",
                userId, recentCourseIdsJson, tagWeightsJson);
    }

    private String eventsBody(String eventId1, String eventId2) {
        return "{\"events\":["
                + "{\"eventId\":\"" + eventId1 + "\",\"courseId\":" + taggedCourseId
                + ",\"event\":\"EXPOSURE\",\"scene\":\"HOME\",\"position\":1,"
                + "\"clientTs\":\"2026-12-04T10:00:00+08:00\"},"
                + "{\"eventId\":\"" + eventId2 + "\",\"courseId\":" + hotCourseId
                + ",\"event\":\"CLICK\",\"scene\":\"HOME\",\"position\":2}"
                + "]}";
    }
}
