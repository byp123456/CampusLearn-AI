package com.campuslearn.common.ratelimit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * 业务限流规则（Implements.md §1.7）：
 * <ul>
 *   <li>登录：IP+账号 5 次/分钟（滑动窗口）</li>
 *   <li>注册：IP 10 次/小时（滑动窗口）</li>
 *   <li>管理端写操作：用户 30 次/分钟（令牌桶）</li>
 *   <li>学习进度上报：用户 120 次/分钟（令牌桶）</li>
 *   <li>M4 T4.4 新增：推荐列表 / 埋点上报 / AI 质量台·FAQ 管理读操作（用户维度令牌桶，阈值与窗口可配）</li>
 * </ul>
 *
 * <p>所有限流 key 均以 {@code rate:<域>:<动作>:<维度值>} 命名，维度值取登录 {@code userId}
 * （登录/注册除外，取其 IP/账号），保证同一用户不同接口互不挤占；Redis Lua 判限原子性由
 * {@link RedisRateLimiter} 负责。窗口秒数只影响令牌补充速率与 {@code Retry-After} 口径，
 * 不改变 429/6001 语义（契约 §1.7/§14）。
 */
@Service
public class RateLimitService {

    private final RedisRateLimiter limiter;
    private final int loginPerMinute;
    private final int registerPerHour;
    private final int adminWritesPerMinute;
    private final int learningProgressPerMinute;
    private final int recommendListPerMinute;
    private final int recommendEventsPerMinute;
    private final int recommendWindowSeconds;
    private final int aiAdminReadPerMinute;
    private final int aiAdminWindowSeconds;

    public RateLimitService(RedisRateLimiter limiter,
                            @Value("${app.rate-limit.login-per-minute:5}") int loginPerMinute,
                            @Value("${app.rate-limit.register-per-hour:10}") int registerPerHour,
                            @Value("${app.rate-limit.admin-writes-per-minute:30}") int adminWritesPerMinute,
                            @Value("${app.rate-limit.learning-progress-per-minute:120}") int learningProgressPerMinute,
                            @Value("${app.rate-limit.recommend.list-per-minute:120}") int recommendListPerMinute,
                            @Value("${app.rate-limit.recommend.events-per-minute:120}") int recommendEventsPerMinute,
                            @Value("${app.rate-limit.recommend.window-seconds:60}") int recommendWindowSeconds,
                            @Value("${app.rate-limit.admin-ai.read-per-minute:120}") int aiAdminReadPerMinute,
                            @Value("${app.rate-limit.admin-ai.window-seconds:60}") int aiAdminWindowSeconds) {
        this.limiter = limiter;
        this.loginPerMinute = positive(loginPerMinute, 5);
        this.registerPerHour = positive(registerPerHour, 10);
        this.adminWritesPerMinute = positive(adminWritesPerMinute, 30);
        this.learningProgressPerMinute = positive(learningProgressPerMinute, 120);
        this.recommendListPerMinute = positive(recommendListPerMinute, 120);
        this.recommendEventsPerMinute = positive(recommendEventsPerMinute, 120);
        this.recommendWindowSeconds = positive(recommendWindowSeconds, 60);
        this.aiAdminReadPerMinute = positive(aiAdminReadPerMinute, 120);
        this.aiAdminWindowSeconds = positive(aiAdminWindowSeconds, 60);
    }

    public void checkLogin(String ip, String account) {
        String key = "rate:login:" + ip + ":" + account;
        if (!limiter.trySlidingWindow(key, loginPerMinute, 60)) {
            throw exceeded(60, loginPerMinute);
        }
    }

    public void checkRegister(String ip) {
        String key = "rate:register:" + ip;
        if (!limiter.trySlidingWindow(key, registerPerHour, 3600)) {
            throw exceeded(3600, registerPerHour);
        }
    }

    public void checkAdminWrite(long userId) {
        checkTokenBucket("rate:admin:" + userId, adminWritesPerMinute, 60);
    }

    /**
     * 学习进度上报限流：120 次/分钟/用户（契约 §1.7 / §19.5）。
     */
    public void checkLearningProgress(long userId) {
        checkTokenBucket("rate:learning:progress:" + userId, learningProgressPerMinute, 60);
    }

    /**
     * 推荐列表限流（M4 T4.4，契约 §7.1）：默认 120 次/分钟/用户，key 按 {@code userId} 隔离。
     */
    public void checkRecommendList(long userId) {
        checkTokenBucket("rate:recommend:list:" + userId, recommendListPerMinute, recommendWindowSeconds);
    }

    /**
     * 推荐埋点上报限流（M4 T4.4，契约 §7.2）：默认 120 次/分钟/用户，与列表限流独立计数。
     */
    public void checkRecommendEvents(long userId) {
        checkTokenBucket("rate:recommend:events:" + userId, recommendEventsPerMinute, recommendWindowSeconds);
    }

    /**
     * AI 质量台 / FAQ 管理读操作限流（M4 T4.4，契约 §9.1/§9.2/§9.4）：
     * 默认 120 次/分钟/用户（比管理端写操作 30 次/分钟更宽，读多写少）；写操作仍由
     * {@code AdminWriteRateLimitInterceptor} 按更严阈值判限。
     */
    public void checkAiAdminRead(long userId) {
        checkTokenBucket("rate:admin-ai:read:" + userId, aiAdminReadPerMinute, aiAdminWindowSeconds);
    }

    private void checkTokenBucket(String key, int limitPerWindow, int windowSeconds) {
        double refillPerSecond = limitPerWindow / (double) windowSeconds;
        if (!limiter.tryTokenBucket(key, limitPerWindow, refillPerSecond)) {
            throw exceeded(windowSeconds, limitPerWindow);
        }
    }

    private RateLimitExceededException exceeded(int windowSeconds, int limit) {
        long resetEpoch = Instant.now().getEpochSecond() + windowSeconds;
        return new RateLimitExceededException(Math.min(windowSeconds, 60), limit, 0, resetEpoch);
    }

    /** 配置防御：非正数阈值/窗口回退默认值，避免误配置导致永久 429 或永不限流。 */
    private static int positive(int value, int defaultValue) {
        return value > 0 ? value : defaultValue;
    }
}
