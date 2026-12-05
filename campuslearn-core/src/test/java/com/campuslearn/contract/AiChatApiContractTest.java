package com.campuslearn.contract;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.AiChatCommand;
import com.campuslearn.ai.dto.AiChatResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.ratelimit.RedisRateLimiter;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.learning.api.LearningAccessApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.net.ConnectException;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 公网 AI 答疑 MockMvc 契约测试（M2 T2.9 / AC-M2-05/08/09，Implements.md §6.1）。
 *
 * <p>真实安全链（关闭 test profile 的 permitAll 链）+ 真实 MySQL（热门课程查询走真实
 * {@code courses} 表）；内部 AI 客户端与 Redis 限流原语以 Mock 隔离，不依赖 ai-service/Redis。
 *
 * <p>覆盖矩阵：
 * <ul>
 *   <li>正常：200 结构/字段透传、traceId 回显、client 恰好调用一次；</li>
 *   <li>参数：question 空/超长、stream=true → 1001；</li>
 *   <li>权限：匿名 401/2001；未开通课程/无可访问课程 → 3003；</li>
 *   <li>降级：AiServiceUnavailableException / AiServiceException(7003) → 200 + AI_BUSY + hotCourses；</li>
 *   <li>FAQ/NONE 由 ai-service 返回时原样透传；</li>
 *   <li>限流：超阈值 → 429/6001 + Retry-After。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class AiChatApiContractTest {

    private static final String TOKEN = "ai-student-token";
    private static final String AUTH = "Bearer " + TOKEN;
    private static final String TRACE_ID = "trace-ai-chat-0001";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private InternalAiClient internalAiClient;
    @MockBean
    private LearningAccessApi learningAccessApi;
    @MockBean
    private RedisRateLimiter redisRateLimiter;

    private long studentId;
    private long accessibleCourseId;
    private long hotTopCourseId;
    private long offShelfCourseId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM courses WHERE title LIKE 'AI契约%'");
        // G4-01（M4 T4.9）：UUID 唯一后缀，避免 System.nanoTime() 末位撞 users.uk_users_username
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        studentId = insertUser("ai_stu_" + suffix);
        long teacherId = insertUser("ai_tea_" + suffix);

        accessibleCourseId = insertCourse("AI契约课程_" + suffix, teacherId, 0, "ON_SHELF");
        hotTopCourseId = insertCourse("AI契约热门1_" + suffix, teacherId, 9_000_005, "ON_SHELF");
        insertCourse("AI契约热门2_" + suffix, teacherId, 9_000_004, "ON_SHELF");
        insertCourse("AI契约热门3_" + suffix, teacherId, 9_000_003, "ON_SHELF");
        insertCourse("AI契约热门4_" + suffix, teacherId, 9_000_002, "ON_SHELF");
        insertCourse("AI契约热门5_" + suffix, teacherId, 9_000_001, "ON_SHELF");
        offShelfCourseId = insertCourse("AI契约热门下架_" + suffix, teacherId, 9_999_999, "OFF_SHELF");

        when(sessionTokenService.getSession(TOKEN))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
        when(learningAccessApi.accessibleCourseIds(anyLong(), anyInt()))
                .thenReturn(List.of(accessibleCourseId));
        when(redisRateLimiter.tryTokenBucket(anyString(), anyInt(), anyDouble())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM courses WHERE title LIKE 'AI契约%'");
        // G4-01（M4 T4.9）：清理本测试用户（users.username 唯一键不再随历史残留累积）
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE 'ai\\_stu\\_%' "
                + "OR username LIKE 'ai\\_tea\\_%'");
    }

    // ------------------------------------------------------------------ 成功 / traceId

    @Test
    @DisplayName("登录用户正常提问：200 结构/字段透传 + traceId 回显 + client 恰好调用一次")
    void successChatShouldPassThroughContractFieldsAndTraceId() throws Exception {
        when(internalAiClient.chat(any())).thenReturn(new AiChatResult(
                "Spring 事务传播级别见第一章 [90001#0]",
                List.of(new AiChatResult.Citation(90001L, 900011L, accessibleCourseId, "Spring 讲义",
                        new BigDecimal("0.87"), "事务传播级别...")),
                new BigDecimal("0.82"),
                false,
                FallbackType.NONE,
                List.of(),
                null,
                "qwen-plus",
                1650L,
                null));

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Spring 事务怎么用", null, "sess-req", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(header().string("X-Trace-Id", TRACE_ID))
                .andExpect(jsonPath("$.data.answer").value("Spring 事务传播级别见第一章 [90001#0]"))
                .andExpect(jsonPath("$.data.citations[0].documentId").value(90001))
                .andExpect(jsonPath("$.data.citations[0].chunkId").value(900011))
                .andExpect(jsonPath("$.data.citations[0].courseId").value(accessibleCourseId))
                .andExpect(jsonPath("$.data.citations[0].similarity").value(0.87))
                .andExpect(jsonPath("$.data.confidence").value(0.82))
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.fallbackType").value("NONE"))
                .andExpect(jsonPath("$.data.faqs").isArray())
                .andExpect(jsonPath("$.data.faqs").isEmpty())
                .andExpect(jsonPath("$.data.model").value("qwen-plus"))
                .andExpect(jsonPath("$.data.latencyMs").value(1650))
                .andExpect(jsonPath("$.data.sessionId").value("sess-req"))
                .andExpect(jsonPath("$.data.hotCourses").doesNotExist());

        ArgumentCaptor<AiChatCommand> captor = ArgumentCaptor.forClass(AiChatCommand.class);
        verify(internalAiClient, times(1)).chat(captor.capture());
        AiChatCommand command = captor.getValue();
        assertThat(command.userId()).isEqualTo(studentId);
        assertThat(command.question()).isEqualTo("Spring 事务怎么用");
        assertThat(command.courseId()).isNull();
        assertThat(command.accessibleCourseIds()).containsExactly(accessibleCourseId);
        assertThat(command.sessionId()).isEqualTo("sess-req");
        assertThat(command.model()).isNull();
    }

    // ------------------------------------------------------------------ 参数 / 权限

    @Test
    @DisplayName("匿名用户 → 401/2001（现有安全链模式）")
    void anonymousChatShouldReturn401() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", null, null, null)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
        verify(internalAiClient, never()).chat(any());
    }

    @Test
    @DisplayName("question 为空 → 400/1001（字段级 errors[]）")
    void blankQuestionShouldReturn1001() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("   ", null, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors[0].field").value("question"));
        verify(internalAiClient, never()).chat(any());
    }

    @Test
    @DisplayName("question 超过 1000 字 → 400/1001")
    void tooLongQuestionShouldReturn1001() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("x".repeat(1001), null, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
        verify(internalAiClient, never()).chat(any());
    }

    @Test
    @DisplayName("stream=true → 400/1001（P1 SSE 未实现），不调用 ai-service")
    void streamTrueShouldReturn1001() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", null, null, true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
        verify(internalAiClient, never()).chat(any());
    }

    @Test
    @DisplayName("指定未开通课程 courseId → 403/3003")
    void courseIdNotAccessibleShouldReturn3003() throws Exception {
        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", 99999999L, null, null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(3003));
        verify(internalAiClient, never()).chat(any());
    }

    @Test
    @DisplayName("用户无任何已开通课程 → 403/3003（提示先选课/开通学习）")
    void noAccessibleCoursesShouldReturn3003() throws Exception {
        when(learningAccessApi.accessibleCourseIds(anyLong(), anyInt())).thenReturn(List.of());

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", null, null, null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(3003));
        verify(internalAiClient, never()).chat(any());
    }

    // ------------------------------------------------------------------ 降级（AC-M2-08）

    @Test
    @DisplayName("ai-service 不可达 → 200 + fallback=true/AI_BUSY + hotCourses（≤5 上架热门）+ traceId，不抛 5xx")
    void aiServiceUnavailableShouldReturn200AiBusyAndHotCourses() throws Exception {
        when(internalAiClient.chat(any())).thenThrow(AiServiceUnavailableException
                .networkFailure("POST /internal/v1/chat", new ConnectException("Connection refused")));

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .header("X-Trace-Id", TRACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Spring 事务怎么用", null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.fallbackType").value("AI_BUSY"))
                .andExpect(jsonPath("$.data.answer").isNotEmpty())
                .andExpect(jsonPath("$.data.citations").isEmpty())
                .andExpect(jsonPath("$.data.faqs").isEmpty())
                .andExpect(jsonPath("$.data.circuitState").isNotEmpty())
                .andExpect(jsonPath("$.data.hotCourses").isArray())
                // 5 条上架热门（未上架课程 student_count 最高但必须被过滤，故 TOP1 = hotTopCourseId）
                .andExpect(jsonPath("$.data.hotCourses.length()").value(5))
                .andExpect(jsonPath("$.data.hotCourses[0].courseId").value(hotTopCourseId))
                .andExpect(jsonPath("$.data.hotCourses[0].title").isNotEmpty())
                // 未上架课程（student_count 最高）不得进入热门兜底
                .andExpect(jsonPath("$.data.hotCourses[*].courseId",
                        not(hasItem((int) offShelfCourseId))))
                // 不向前端泄露网络异常/内部错误细节
                .andExpect(content().string(not(containsString("Connection refused"))));
        verify(internalAiClient, times(1)).chat(any());
    }

    @Test
    @DisplayName("ai-service 7003 依赖超时 → 同样 200 + AI_BUSY 降级（不向前端暴露 7003）")
    void aiService7003ShouldAlsoDegradeToAiBusy() throws Exception {
        when(internalAiClient.chat(any())).thenThrow(new AiServiceException(
                ErrorCode.AI_DEPENDENCY_TIMEOUT.getCode(), 503, "trace-ai", "pgvector 超时"));

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.fallbackType").value("AI_BUSY"))
                .andExpect(jsonPath("$.data.hotCourses").isNotEmpty())
                .andExpect(content().string(not(containsString("7003"))))
                .andExpect(content().string(not(containsString("pgvector"))));
    }

    // ------------------------------------------------------------------ 透传（FAQ / NONE）

    @Test
    @DisplayName("ai-service 低置信 FAQ 兜底原样透传（fallbackType=FAQ + faqs[]，citations=[]）")
    void faqFallbackShouldPassThrough() throws Exception {
        when(internalAiClient.chat(any())).thenReturn(new AiChatResult(
                "未找到可靠内容，建议联系教师", List.of(), new BigDecimal("0.21"), true,
                FallbackType.FAQ,
                List.of(new AiChatResult.FaqItem(7L, "怎么联系老师", "在课程页咨询教师")),
                null, null, 12L, null));

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("怎么联系老师", null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.fallbackType").value("FAQ"))
                .andExpect(jsonPath("$.data.answer").value("未找到可靠内容，建议联系教师"))
                .andExpect(jsonPath("$.data.faqs[0].faqId").value(7))
                .andExpect(jsonPath("$.data.faqs[0].answer").value("在课程页咨询教师"))
                .andExpect(jsonPath("$.data.citations").isEmpty())
                .andExpect(jsonPath("$.data.hotCourses").doesNotExist());
    }

    @Test
    @DisplayName("ai-service 未找到（fallbackType=NONE）原样透传")
    void noneFallbackShouldPassThrough() throws Exception {
        when(internalAiClient.chat(any())).thenReturn(new AiChatResult(
                "未找到可靠内容", List.of(), new BigDecimal("0.10"), true, FallbackType.NONE,
                List.of(), null, null, 6L, null));

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.fallbackType").value("NONE"))
                .andExpect(jsonPath("$.data.answer").value("未找到可靠内容"));
    }

    // ------------------------------------------------------------------ 限流

    @Test
    @DisplayName("超过答疑限流阈值 → 429/6001 + Retry-After/X-RateLimit-*，不调用 ai-service")
    void rateLimitedShouldReturn429And6001() throws Exception {
        when(redisRateLimiter.tryTokenBucket(anyString(), anyInt(), anyDouble())).thenReturn(false);

        mockMvc.perform(post("/api/v1/ai/chat")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("q", null, null, null)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(6001))
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Limit", "20"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"));
        verify(internalAiClient, never()).chat(any());
    }

    // ------------------------------------------------------------------ helpers

    private static String body(String question, Long courseId, String sessionId, Boolean stream) {
        StringBuilder json = new StringBuilder("{\"question\":\"").append(question).append('"');
        if (courseId != null) {
            json.append(",\"courseId\":").append(courseId);
        }
        if (sessionId != null) {
            json.append(",\"sessionId\":\"").append(sessionId).append('"');
        }
        if (stream != null) {
            json.append(",\"stream\":").append(stream);
        }
        return json.append('}').toString();
    }

    private long insertUser(String username) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,status,version) "
                            + "VALUES (?,?,?,?, 'STUDENT','ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertCourse(String title, long teacherId, int studentCount, String status) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,0,?,?,?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "测试");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setInt(6, studentCount);
            statement.setString(7, status);
            statement.setLong(8, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}
