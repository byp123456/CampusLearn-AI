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
 * </ul>
 */
@Service
public class RateLimitService {

    private final RedisRateLimiter limiter;
    private final int loginPerMinute;
    private final int registerPerHour;
    private final int adminWritesPerMinute;

    public RateLimitService(RedisRateLimiter limiter,
                            @Value("${app.rate-limit.login-per-minute:5}") int loginPerMinute,
                            @Value("${app.rate-limit.register-per-hour:10}") int registerPerHour,
                            @Value("${app.rate-limit.admin-writes-per-minute:30}") int adminWritesPerMinute) {
        this.limiter = limiter;
        this.loginPerMinute = loginPerMinute;
        this.registerPerHour = registerPerHour;
        this.adminWritesPerMinute = adminWritesPerMinute;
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
        double refillPerSecond = adminWritesPerMinute / 60.0;
        if (!limiter.tryTokenBucket("rate:admin:" + userId, adminWritesPerMinute, refillPerSecond)) {
            throw exceeded(60, adminWritesPerMinute);
        }
    }

    private RateLimitExceededException exceeded(int windowSeconds, int limit) {
        long resetEpoch = Instant.now().getEpochSecond() + windowSeconds;
        return new RateLimitExceededException(Math.min(windowSeconds, 60), limit, 0, resetEpoch);
    }
}
