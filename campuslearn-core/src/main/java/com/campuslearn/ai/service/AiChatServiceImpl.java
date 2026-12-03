package com.campuslearn.ai.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.config.AiChatProperties;
import com.campuslearn.ai.dto.AiChatCommand;
import com.campuslearn.ai.dto.AiChatRequest;
import com.campuslearn.ai.dto.AiChatResult;
import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.vo.AiChatResponseVO;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.ratelimit.RateLimitExceededException;
import com.campuslearn.common.ratelimit.RedisRateLimiter;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.course.api.CourseBrief;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.api.LearningAccessApi;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 公网 AI 答疑编排实现（M2 T2.9）。
 *
 * <p>关键约束（可机械审查）：
 * <ol>
 *   <li><b>无事务</b>：本类与 {@link #chat} 均不加 {@code @Transactional}，远程调用天然在事务外
 *       （AGENTS §5.1；测试 {@code AiChatServiceImplTest#chatMustNotOpenTransaction} 守门）；</li>
 *   <li><b>可访问课程 3003</b>：只经 {@link LearningAccessApi} 拿已开通课程；课程指定但不在集合内、
 *       或用户无任何可访问课程 → 3003；绝不跨模块注入 learning Mapper；</li>
 *   <li><b>限流</b>：契约 §1.7 答疑 20 次/分钟/用户（令牌桶）；Redis Lua 原子判限，key 含 userId，
 *       超阈值抛 {@link RateLimitExceededException} → 全局处理器 429/6001（不在 synchronized 内做 Redis 调用）；</li>
 *   <li><b>降级</b>：内部调用由名为 {@code aiServiceChat} 的 Resilience4j CircuitBreaker 包裹
 *       （failureRate 50%/窗口 20/open 30s，见 {@link AiChatProperties.CircuitBreaker}）；
 *       ai-service 不可达/超时/7002/7003/签名失败/熔断打开 → 200 + {@code fallback=true} +
 *       {@code fallbackType=AI_BUSY} + 热门课程，<b>不向前端抛 5xx</b>；</li>
 *   <li><b>FAQ/NONE 透传</b>：ai-service 自身的低置信 FAQ/未找到兜底原样返回（不改写 answer/faqs）；</li>
 *   <li><b>日志</b>：只记录 traceId/fallbackType/latencyMs/问题哈希与长度，<b>不打印 question 明文</b>。</li>
 * </ol>
 */
@Slf4j
@Service
public class AiChatServiceImpl implements AiChatService {

    /** 日志中问题摘要的哈希截断长度（不落明文，用于同问题聚合排查）。 */
    static final int QUESTION_HASH_LOG_LENGTH = 16;

    private final InternalAiClient internalAiClient;
    private final LearningAccessApi learningAccessApi;
    private final CourseQueryApi courseQueryApi;
    private final RedisRateLimiter redisRateLimiter;
    private final CircuitBreaker aiServiceChatCircuitBreaker;
    private final AiChatProperties properties;

    public AiChatServiceImpl(InternalAiClient internalAiClient,
                             LearningAccessApi learningAccessApi,
                             CourseQueryApi courseQueryApi,
                             RedisRateLimiter redisRateLimiter,
                             CircuitBreaker aiServiceChatCircuitBreaker,
                             AiChatProperties properties) {
        this.internalAiClient = Objects.requireNonNull(internalAiClient, "internalAiClient");
        this.learningAccessApi = Objects.requireNonNull(learningAccessApi, "learningAccessApi");
        this.courseQueryApi = Objects.requireNonNull(courseQueryApi, "courseQueryApi");
        this.redisRateLimiter = Objects.requireNonNull(redisRateLimiter, "redisRateLimiter");
        this.aiServiceChatCircuitBreaker = Objects.requireNonNull(aiServiceChatCircuitBreaker,
                "aiServiceChatCircuitBreaker");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public AiChatResponseVO chat(AiChatRequest request) {
        UserPrincipal user = CurrentUser.get();
        long startNanos = System.nanoTime();
        // P1 SSE 未实现：stream=true 属于业务语义，不由 Bean Validation 表达（§6.1/§6.3）
        if (request.streamRequested()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "流式答疑暂未支持（P1），请使用 stream=false 的非流式请求");
        }
        checkRateLimit(user.userId());

        String question = request.question().trim();
        List<Long> accessibleCourseIds = resolveAccessibleCourseIds(user.userId(), request.courseId());
        AiChatCommand command = new AiChatCommand(
                user.userId(),
                question,
                request.courseId(),
                accessibleCourseIds,
                properties.modelOrNull(),
                blankToNull(request.sessionId()));

        try {
            AiChatResult result = aiServiceChatCircuitBreaker.executeSupplier(() -> internalAiClient.chat(command));
            return toResponse(result, request, startNanos);
        } catch (AiServiceException | CallNotPermittedException ex) {
            // AC-M2-08：ai-service 不可达/超时/7002/7003/签名失败/熔断打开 → 200 + AI_BUSY，绝不 5xx
            return fallback(request, user, ex, startNanos);
        }
    }

    // ------------------------------------------------------------------ 可访问课程（3003）

    /**
     * 计算并校验本次答疑的可访问课程范围。
     *
     * <p>规则（任务 T2.9）：指定 {@code courseId} 但不在已开通集合 → 3003；未指定且无任何可访问课程
     * → 3003（提示先选课/开通学习）；否则把可访问集合传给 ai-service，禁止跨课程检索。
     */
    private List<Long> resolveAccessibleCourseIds(long userId, Long requestedCourseId) {
        List<Long> accessible = learningAccessApi.accessibleCourseIds(userId, properties.maxAccessibleCourses());
        if (accessible == null || accessible.isEmpty()) {
            throw new BizException(ErrorCode.LEARNING_NOT_ENTITLED, "暂无已开通的课程，请先选课/开通学习后再提问");
        }
        if (requestedCourseId != null && !accessible.contains(requestedCourseId)) {
            throw new BizException(ErrorCode.LEARNING_NOT_ENTITLED, "未开通该课程的学习，无法使用该课程答疑");
        }
        return List.copyOf(accessible);
    }

    // ------------------------------------------------------------------ 限流（§1.7）

    /**
     * 答疑限流：用户维度令牌桶（默认 20 次/分钟，{@code app.ai.chat.rate-limit-*} 可配）。
     *
     * <p>Redis 判限与写入由 {@link RedisRateLimiter} 的 Lua 脚本原子完成，本方法不做 synchronized。
     */
    private void checkRateLimit(long userId) {
        int limit = properties.rateLimitPerMinute();
        int windowSeconds = properties.rateLimitWindowSeconds();
        double refillPerSecond = limit / (double) windowSeconds;
        if (!redisRateLimiter.tryTokenBucket("rate:ai:chat:" + userId, limit, refillPerSecond)) {
            long resetEpochSeconds = Instant.now().getEpochSecond() + windowSeconds;
            log.warn("ai chat rate limited traceId={} userId={} limit={} windowSeconds={}",
                    TraceContext.currentTraceId(), userId, limit, windowSeconds);
            throw new RateLimitExceededException(Math.min(windowSeconds, 60), limit, 0, resetEpochSeconds);
        }
    }

    // ------------------------------------------------------------------ 响应映射 / 降级

    /**
     * ai-service 正常/兜底响应 → 公网 VO：FAQ/NONE 等兜底原样透传，不附加业务侧热门课程。
     */
    private AiChatResponseVO toResponse(AiChatResult result, AiChatRequest request, long startNanos) {
        FallbackType fallbackType = result.fallbackType() == null ? FallbackType.NONE : result.fallbackType();
        List<AiChatResponseVO.CitationVO> citations = result.citations() == null
                ? List.of()
                : result.citations().stream()
                .filter(Objects::nonNull)
                .map(citation -> new AiChatResponseVO.CitationVO(
                        citation.documentId(), citation.chunkId(), citation.courseId(), citation.title(),
                        citation.similarity(), citation.snippet()))
                .toList();
        List<AiChatResponseVO.FaqVO> faqs = result.faqs() == null
                ? List.of()
                : result.faqs().stream()
                .filter(Objects::nonNull)
                .map(faq -> new AiChatResponseVO.FaqVO(faq.faqId(), faq.question(), faq.answer()))
                .toList();
        long latencyMs = elapsedMillis(startNanos);
        log.info("ai chat completed traceId={} fallback={} fallbackType={} latencyMs={} serverLatencyMs={} "
                        + "questionHash={} questionLength={} citationCount={} faqCount={} circuitState={}",
                TraceContext.currentTraceId(), result.fallback(), fallbackType, latencyMs, result.latencyMs(),
                questionHash(request.question()), request.question().length(), citations.size(), faqs.size(),
                result.circuitState());
        return new AiChatResponseVO(
                result.answer(),
                citations,
                result.confidence() == null ? BigDecimal.ZERO : result.confidence(),
                result.fallback(),
                fallbackType,
                faqs,
                null,
                result.circuitState(),
                result.model(),
                result.latencyMs(),
                firstNonBlank(result.sessionId(), request.sessionId()));
    }

    /**
     * 业务侧降级：200 + {@code fallback=true, fallbackType=AI_BUSY} + 热门课程（≤配置条数）。
     *
     * <p>日志含 traceId/fallbackType/latencyMs；异常只记类名与内部 code（不打印堆栈给前端）。
     */
    private AiChatResponseVO fallback(AiChatRequest request, UserPrincipal user,
                                      RuntimeException cause, long startNanos) {
        long latencyMs = elapsedMillis(startNanos);
        String circuitState = aiServiceChatCircuitBreaker.getState().name();
        log.warn("ai chat degraded traceId={} userId={} fallbackType={} circuitState={} latencyMs={} "
                        + "questionHash={} questionLength={} errorType={} internalCode={}",
                TraceContext.currentTraceId(), user.userId(), FallbackType.AI_BUSY, circuitState, latencyMs,
                questionHash(request.question()), request.question().length(),
                cause.getClass().getSimpleName(), internalCode(cause));
        List<AiChatResponseVO.HotCourseVO> hotCourses = loadHotCourses();
        return new AiChatResponseVO(
                properties.fallback().aiBusyAnswer(),
                List.of(),
                BigDecimal.ZERO,
                true,
                FallbackType.AI_BUSY,
                List.of(),
                hotCourses,
                circuitState,
                null,
                latencyMs,
                blankToNull(request.sessionId()));
    }

    /**
     * 降级兜底的热门课程：上架课程按学习人数降序 ≤5 条（{@code app.ai.chat.hot-courses-size}）。
     *
     * <p>若课程查询也失败（极端情况：DB 不可用），则兜底链路整体失败 → 7002（契约 §6.1
     * "AI 完全不可用且兜底失败，应极少"），由全局异常处理器映射 503；正常 ai-service 故障不会走到这里。
     */
    private List<AiChatResponseVO.HotCourseVO> loadHotCourses() {
        try {
            int size = properties.hotCoursesSize();
            if (size <= 0) {
                return List.of();
            }
            List<CourseBrief> briefs = courseQueryApi.hotCourses(size);
            if (briefs == null || briefs.isEmpty()) {
                return List.of();
            }
            List<AiChatResponseVO.HotCourseVO> hotCourses = new ArrayList<>(briefs.size());
            for (CourseBrief brief : briefs) {
                if (brief != null) {
                    hotCourses.add(new AiChatResponseVO.HotCourseVO(
                            brief.courseId(), brief.title(), brief.coverUrl()));
                }
            }
            return hotCourses;
        } catch (RuntimeException ex) {
            log.error("ai chat fallback hot courses failed traceId={}", TraceContext.currentTraceId(), ex);
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务暂不可用，请稍后重试");
        }
    }

    // ------------------------------------------------------------------ helpers

    /**
     * 问题摘要：sha256 前 16 位小写 hex（只用于日志聚合，不可逆；禁止打印明文）。
     */
    static String questionHash(String question) {
        if (question == null || question.isBlank()) {
            return "";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(question.trim().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16))
                        .append(Character.forDigit(b & 0xF, 16));
            }
            return sb.substring(0, QUESTION_HASH_LOG_LENGTH);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必备算法，走不到这里；兜底不打印明文
            return "hash-unavailable";
        }
    }

    private static Integer internalCode(RuntimeException cause) {
        return cause instanceof AiServiceException aiException ? aiException.getInternalCode() : null;
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second == null || second.isBlank() ? null : second.trim();
    }
}
