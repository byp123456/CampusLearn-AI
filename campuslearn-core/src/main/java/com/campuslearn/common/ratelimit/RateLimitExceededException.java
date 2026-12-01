package com.campuslearn.common.ratelimit;

import lombok.Getter;

/**
 * 限流异常：由全局异常处理器映射为 429/6001，并写入 Retry-After/X-RateLimit-* 响应头。
 */
@Getter
public class RateLimitExceededException extends RuntimeException {

    private final int retryAfterSeconds;
    private final int limit;
    private final int remaining;
    private final long resetEpochSeconds;

    public RateLimitExceededException(int retryAfterSeconds, int limit, int remaining, long resetEpochSeconds) {
        super("请求过于频繁，请稍后再试");
        this.retryAfterSeconds = retryAfterSeconds;
        this.limit = limit;
        this.remaining = remaining;
        this.resetEpochSeconds = resetEpochSeconds;
    }
}
