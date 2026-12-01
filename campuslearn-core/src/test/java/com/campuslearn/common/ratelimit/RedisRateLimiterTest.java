package com.campuslearn.common.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RedisRateLimiterTest {

    @Test
    void slidingWindowShouldAllowWhenScriptReturnsOne() {
        RedisRateLimiter limiter = new RedisRateLimiter(null) {
            @Override
            Long execute(DefaultRedisScript<Long> script, List<String> keys, Object... args) {
                return 1L;
            }
        };

        assertThat(limiter.trySlidingWindow("rate:login:ip:acc", 5, 60)).isTrue();
    }

    @Test
    void slidingWindowShouldRejectWhenScriptReturnsZero() {
        RedisRateLimiter limiter = new RedisRateLimiter(null) {
            @Override
            Long execute(DefaultRedisScript<Long> script, List<String> keys, Object... args) {
                return 0L;
            }
        };

        assertThat(limiter.trySlidingWindow("rate:login:ip:acc", 5, 60)).isFalse();
    }

    @Test
    void tokenBucketShouldRejectWhenEmpty() {
        RedisRateLimiter limiter = new RedisRateLimiter(null) {
            @Override
            Long execute(DefaultRedisScript<Long> script, List<String> keys, Object... args) {
                return 0L;
            }
        };

        assertThat(limiter.tryTokenBucket("rate:admin:1", 30, 0.5)).isFalse();
    }
}
