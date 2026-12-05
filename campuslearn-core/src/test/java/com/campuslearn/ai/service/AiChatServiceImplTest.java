package com.campuslearn.ai.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.config.AiChatProperties;
import com.campuslearn.ai.config.AiChatResilienceConfig;
import com.campuslearn.ai.dto.AiChatCommand;
import com.campuslearn.ai.dto.AiChatRequest;
import com.campuslearn.ai.dto.AiChatResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.ai.vo.AiChatResponseVO;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.ratelimit.RateLimitExceededException;
import com.campuslearn.common.ratelimit.RedisRateLimiter;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.course.api.CourseBrief;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.api.LearningAccessApi;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link AiChatServiceImpl} 单测（M2 T2.9）：可访问课程规则/限流/降级/熔断/透传/日志安全/事务边界。
 *
 * <p>用真实 Resilience4j {@link CircuitBreaker}（窗口 2、失败率 50%、open 30s）验证“失败两次 → OPEN →
 * 后续快速降级”，不依赖 ai-service/MySQL/Redis（Redis 限流原语被 mock，其原子性由
 * {@code RedisRateLimiterTest} 覆盖）。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiChatServiceImplTest {

    private static final long USER_ID = 10001L;
    private static final long COURSE_ID = 20001L;
    private static final long HOT_COURSE_ID = 20002L;
    private static final String TRACE_ID = "trace-svc-0001";
    private static final String AI_BUSY_TEXT = "AI 服务繁忙，请稍后重试。";

    @Mock
    private InternalAiClient internalAiClient;
    @Mock
    private LearningAccessApi learningAccessApi;
    @Mock
    private CourseQueryApi courseQueryApi;
    @Mock
    private RedisRateLimiter redisRateLimiter;

    private AiChatServiceImpl service;

    @BeforeEach
    void setUp() {
        AiChatProperties properties = new AiChatProperties(20, 60, 100, 5, "",
                new AiChatProperties.Fallback(AI_BUSY_TEXT),
                new AiChatProperties.CircuitBreaker(50f, 2, 2, 30, 10_000, 50f, 1));
        CircuitBreaker circuitBreaker = CircuitBreaker.of(
                AiChatResilienceConfig.CIRCUIT_BREAKER_NAME,
                CircuitBreakerConfig.custom()
                        .slidingWindowSize(2)
                        .minimumNumberOfCalls(2)
                        .failureRateThreshold(50f)
                        .slowCallRateThreshold(50f)
                        .slowCallDurationThreshold(Duration.ofSeconds(10))
                        .waitDurationInOpenState(Duration.ofSeconds(30))
                        .permittedNumberOfCallsInHalfOpenState(1)
                        .build());
        service = new AiChatServiceImpl(internalAiClient, learningAccessApi, courseQueryApi,
                redisRateLimiter, circuitBreaker, properties);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(USER_ID, Role.STUDENT), "token", List.of()));
        TraceContext.set(TRACE_ID);
        when(learningAccessApi.accessibleCourseIds(eq(USER_ID), anyInt())).thenReturn(List.of(COURSE_ID));
        when(redisRateLimiter.tryTokenBucket(anyString(), anyInt(), anyDouble())).thenReturn(true);
        when(courseQueryApi.hotCourses(anyInt()))
                .thenReturn(List.of(new CourseBrief(HOT_COURSE_ID, "热门课程", "https://cdn/hot.png")));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TraceContext.clear();
    }

    // ------------------------------------------------------------------ 正常链路

    @Test
    @DisplayName("正常回答：§6.1 字段透传 + 内部命令携带 userId/question/accessibleCourseIds（model 留空不发送）")
    void chat_mapsAnswerAndBuildsCommand() {
        when(internalAiClient.chat(any())).thenReturn(answeredResult());

        AiChatResponseVO response = service.chat(request("  Spring 事务怎么用  ", COURSE_ID, "sess-req"));

        assertThat(response.answer()).isEqualTo("答案：见第一章");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().get(0).documentId()).isEqualTo(90001L);
        assertThat(response.confidence()).isEqualByComparingTo("0.82");
        assertThat(response.fallback()).isFalse();
        assertThat(response.fallbackType()).isEqualTo(FallbackType.NONE);
        assertThat(response.faqs()).isEmpty();
        assertThat(response.hotCourses()).isNull();
        assertThat(response.circuitState()).isNull();
        assertThat(response.model()).isEqualTo("qwen-plus");
        assertThat(response.latencyMs()).isEqualTo(1650L);
        // ai-service 回显 sessionId 优先；缺省时回退请求 sessionId
        assertThat(response.sessionId()).isEqualTo("sess-from-ai");

        ArgumentCaptor<AiChatCommand> captor = ArgumentCaptor.forClass(AiChatCommand.class);
        verify(internalAiClient, times(1)).chat(captor.capture());
        AiChatCommand command = captor.getValue();
        assertThat(command.userId()).isEqualTo(USER_ID);
        assertThat(command.question()).isEqualTo("Spring 事务怎么用");
        assertThat(command.courseId()).isEqualTo(COURSE_ID);
        assertThat(command.accessibleCourseIds()).containsExactly(COURSE_ID);
        assertThat(command.model()).as("model 留空=交给 ai-service 默认配置，禁止硬编码").isNull();
        assertThat(command.sessionId()).isEqualTo("sess-req");
    }

    @Test
    @DisplayName("ai-service FAQ 兜底原样透传（fallbackType=FAQ + faqs[]，不附加业务侧热门课程）")
    void chat_passesThroughFaqFallback() {
        when(internalAiClient.chat(any())).thenReturn(new AiChatResult(
                "未找到可靠内容，建议联系教师", List.of(), new BigDecimal("0.21"), true,
                FallbackType.FAQ,
                List.of(new AiChatResult.FaqItem(7L, "怎么联系老师", "在课程页咨询教师")),
                null, null, 12L, null));

        AiChatResponseVO response = service.chat(request("怎么联系老师", null, null));

        assertThat(response.fallback()).isTrue();
        assertThat(response.fallbackType()).isEqualTo(FallbackType.FAQ);
        assertThat(response.answer()).isEqualTo("未找到可靠内容，建议联系教师");
        assertThat(response.faqs()).hasSize(1);
        assertThat(response.faqs().get(0).faqId()).isEqualTo(7L);
        assertThat(response.citations()).isEmpty();
        assertThat(response.hotCourses()).isNull();
    }

    @Test
    @DisplayName("ai-service 未找到（fallbackType=NONE）原样透传")
    void chat_passesThroughNoneFallback() {
        when(internalAiClient.chat(any())).thenReturn(new AiChatResult(
                "未找到可靠内容", List.of(), new BigDecimal("0.10"), true, FallbackType.NONE,
                List.of(), null, null, 6L, null));

        AiChatResponseVO response = service.chat(request("q", null, null));

        assertThat(response.fallbackType()).isEqualTo(FallbackType.NONE);
        assertThat(response.fallback()).isTrue();
        assertThat(response.answer()).isEqualTo("未找到可靠内容");
    }

    // ------------------------------------------------------------------ 参数 / 权限 / 限流

    @Test
    @DisplayName("stream=true → 1001（P1 SSE 未实现），不发限流/远程调用")
    void chat_streamTrue_returns1001() {
        AiChatRequest streamRequest = new AiChatRequest("q", null, null, true);

        assertThatThrownBy(() -> service.chat(streamRequest))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verifyNoInteractions(redisRateLimiter);
        verifyNoInteractions(internalAiClient);
    }

    @Test
    @DisplayName("问答限流：用户令牌桶超阈值 → RateLimitExceededException（映射 429/6001），不调用 ai-service")
    void chat_rateLimited_returns6001() {
        when(redisRateLimiter.tryTokenBucket(anyString(), anyInt(), anyDouble())).thenReturn(false);

        assertThatThrownBy(() -> service.chat(request("q", null, null)))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> {
                    RateLimitExceededException rate = (RateLimitExceededException) ex;
                    assertThat(rate.getLimit()).isEqualTo(20);
                    assertThat(rate.getRetryAfterSeconds()).isPositive();
                });
        verify(redisRateLimiter).tryTokenBucket(eq("rate:ai:chat:" + USER_ID), eq(20), anyDouble());
        verifyNoInteractions(internalAiClient);
    }

    @Test
    @DisplayName("可访问课程：指定 courseId 不在已开通集合 → 3003，不调用 ai-service")
    void chat_courseIdNotAccessible_returns3003() {
        assertThatThrownBy(() -> service.chat(request("q", 99999L, null)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.LEARNING_NOT_ENTITLED));
        verifyNoInteractions(internalAiClient);
    }

    @Test
    @DisplayName("可访问课程：用户无任何已开通课程 → 3003（提示先选课/开通学习）")
    void chat_noAccessibleCourses_returns3003() {
        when(learningAccessApi.accessibleCourseIds(eq(USER_ID), anyInt())).thenReturn(List.of());

        assertThatThrownBy(() -> service.chat(request("q", null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.LEARNING_NOT_ENTITLED));
        verifyNoInteractions(internalAiClient);
    }

    // ------------------------------------------------------------------ 降级 / 熔断

    @Test
    @DisplayName("ai-service 网络不可达 → 200 结构 fallback=true/AI_BUSY + hotCourses（不抛 5xx）")
    void chat_aiServiceUnavailable_degradesToAiBusy() {
        when(internalAiClient.chat(any())).thenThrow(AiServiceUnavailableException
                .networkFailure("POST /internal/v1/chat", new ConnectException("Connection refused")));

        AiChatResponseVO response = service.chat(request("Spring 事务怎么用", null, null));

        assertThat(response.fallback()).isTrue();
        assertThat(response.fallbackType()).isEqualTo(FallbackType.AI_BUSY);
        assertThat(response.answer()).isEqualTo(AI_BUSY_TEXT);
        assertThat(response.citations()).isEmpty();
        assertThat(response.faqs()).isEmpty();
        assertThat(response.hotCourses()).hasSize(1);
        assertThat(response.hotCourses().get(0).courseId()).isEqualTo(HOT_COURSE_ID);
        assertThat(response.circuitState()).isNotNull();
    }

    @Test
    @DisplayName("ai-service 7003 依赖超时 → 同样 AI_BUSY 降级（不向前端暴露 7003/内部细节）")
    void chat_aiService7003_degradesToAiBusy() {
        when(internalAiClient.chat(any())).thenThrow(
                new AiServiceException(ErrorCode.AI_DEPENDENCY_TIMEOUT.getCode(), 503, "trace-ai", "pgvector 超时"));

        AiChatResponseVO response = service.chat(request("q", null, null));

        assertThat(response.fallback()).isTrue();
        assertThat(response.fallbackType()).isEqualTo(FallbackType.AI_BUSY);
        assertThat(response.hotCourses()).isNotEmpty();
        assertThat(response.circuitState()).isNotBlank();
    }

    @Test
    @DisplayName("熔断：连续失败达阈值 → OPEN → 后续请求快速降级（client 只被调用阈值次数）")
    void chat_circuitBreakerOpensAndFastFails() {
        when(internalAiClient.chat(any())).thenThrow(AiServiceUnavailableException
                .networkFailure("POST /internal/v1/chat", new ConnectException("Connection refused")));

        AiChatResponseVO first = service.chat(request("q1", null, null));
        AiChatResponseVO second = service.chat(request("q2", null, null));
        AiChatResponseVO third = service.chat(request("q3", null, null));

        assertThat(first.fallbackType()).isEqualTo(FallbackType.AI_BUSY);
        assertThat(second.fallbackType()).isEqualTo(FallbackType.AI_BUSY);
        assertThat(third.fallbackType()).isEqualTo(FallbackType.AI_BUSY);
        assertThat(third.circuitState()).isEqualTo("OPEN");
        verify(internalAiClient, times(2)).chat(any());
        // 熔断打开后不再打 ai-service，但仍返回热门课程降级
        verify(courseQueryApi, times(3)).hotCourses(anyInt());
    }

    @Test
    @DisplayName("极端情况：降级兜底的热门课程查询也失败 → 7002（AI 完全不可用且兜底失败）")
    void chat_hotCourseLookupFailure_returns7002() {
        when(internalAiClient.chat(any())).thenThrow(AiServiceUnavailableException
                .networkFailure("POST /internal/v1/chat", new ConnectException("refused")));
        when(courseQueryApi.hotCourses(anyInt())).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> service.chat(request("q", null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.AI_UNAVAILABLE));
    }

    // ------------------------------------------------------------------ 事务 / 日志安全

    @Test
    @DisplayName("问答入口不得开启事务（远程调用必须在事务外，AGENTS §5.1）")
    void chatMustNotOpenTransaction() {
        assertThat(AnnotatedElementUtils.hasAnnotation(AiChatServiceImpl.class, Transactional.class)).isFalse();
        assertThat(Arrays.stream(AiChatServiceImpl.class.getDeclaredMethods())
                .noneMatch(method -> AnnotatedElementUtils.hasAnnotation(method, Transactional.class))).isTrue();
        assertThat(AnnotatedElementUtils.hasAnnotation(AiChatService.class, Transactional.class)).isFalse();
    }

    @Test
    @DisplayName("日志含 traceId/fallbackType/latencyMs，但不打印 question 明文")
    void logsContainTraceIdButNotQuestionPlaintext() {
        Logger logger = (Logger) LoggerFactory.getLogger(AiChatServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String secretQuestion = "我的私密问题内容XYZ";
            when(internalAiClient.chat(any())).thenReturn(answeredResult());

            service.chat(request(secretQuestion, null, null));

            String logs = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .collect(Collectors.joining("\n"));
            assertThat(logs).contains(TRACE_ID).contains("fallbackType=NONE").contains("latencyMs=")
                    .contains("questionHash=");
            assertThat(logs).doesNotContain(secretQuestion);
        } finally {
            logger.detachAppender(appender);
        }
    }

    /**
     * M4 T4.4 日志脱敏抽查：成功路径与降级路径（WARN）都不得输出 question/token/password/secret 明文。
     *
     * <p>SQL 里常见敏感样例（密码、token、secret）直接拼入 question，断言日志中一个字节都不出现；
     * 只允许出现 {@code questionHash=} 摘要与 {@code questionLength=} 长度。
     */
    @Test
    @DisplayName("日志脱敏抽查：成功+降级路径均无 question/token/password/secret 明文，仅 questionHash")
    void logsNeverLeakQuestionTokenPasswordOrSecret() {
        Logger logger = (Logger) LoggerFactory.getLogger(AiChatServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String sensitiveQuestion = "我的密码是 P@ssw0rd-2026，token=sk-live-secret-ABC，secret=内部签名密钥";
            when(internalAiClient.chat(any())).thenReturn(answeredResult());
            service.chat(request(sensitiveQuestion, null, null));

            when(internalAiClient.chat(any())).thenThrow(AiServiceUnavailableException
                    .networkFailure("POST /internal/v1/chat", new ConnectException("refused")));
            service.chat(request(sensitiveQuestion, null, null));

            String logs = appender.list.stream()
                    .map(event -> event.getLevel() + " " + event.getFormattedMessage())
                    .collect(Collectors.joining("\n"));
            assertThat(logs).contains("questionHash=");
            assertThat(logs).doesNotContain(sensitiveQuestion);
            assertThat(logs).doesNotContain("P@ssw0rd-2026");
            assertThat(logs).doesNotContain("sk-live-secret-ABC");
            assertThat(logs).doesNotContain("secret=内部签名密钥");
            assertThat(logs).doesNotContain("token=sk");
            // 降级路径仍记录 traceId/fallbackType/内部错误类型（可排查但不泄密）
            assertThat(logs).contains("ai chat degraded").contains("fallbackType=AI_BUSY")
                    .contains("errorType=AiServiceUnavailableException");
        } finally {
            logger.detachAppender(appender);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static AiChatRequest request(String question, Long courseId, String sessionId) {
        return new AiChatRequest(question, courseId, sessionId, false);
    }

    private static AiChatResult answeredResult() {
        return new AiChatResult(
                "答案：见第一章",
                List.of(new AiChatResult.Citation(90001L, 900011L, COURSE_ID, "Spring 讲义",
                        new BigDecimal("0.87"), "事务传播级别...")),
                new BigDecimal("0.82"),
                false,
                FallbackType.NONE,
                List.of(),
                null,
                "qwen-plus",
                1650L,
                "sess-from-ai");
    }
}
