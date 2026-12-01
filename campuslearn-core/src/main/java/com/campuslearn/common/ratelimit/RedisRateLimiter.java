package com.campuslearn.common.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Redis 限流原语：滑动窗口（登录/注册）与令牌桶（管理端写操作）。
 *
 * <p>Lua 脚本保证判限与写入原子；只使用 Redis 3.2 兼容命令（ZSET/HASH），见 D-04。
 */
@Component
public class RedisRateLimiter {

    private static final String SLIDING_WINDOW_SCRIPT = """
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]
            redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
            local count = redis.call('ZCARD', key)
            if count >= limit then
              return 0
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return 1
            """;

    private static final String TOKEN_BUCKET_SCRIPT = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refillPerSecond = tonumber(ARGV[2])
            local now = tonumber(ARGV[3])
            local data = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil then
              tokens = capacity
              ts = now
            end
            local delta = math.max(0, now - ts)
            tokens = math.min(capacity, tokens + delta * refillPerSecond)
            if tokens < 1 then
              redis.call('HMSET', key, 'tokens', tokens, 'ts', now)
              redis.call('PEXPIRE', key, 60000)
              return 0
            end
            tokens = tokens - 1
            redis.call('HMSET', key, 'tokens', tokens, 'ts', now)
            redis.call('PEXPIRE', key, 60000)
            return 1
            """;

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> slidingWindowScript;
    private final DefaultRedisScript<Long> tokenBucketScript;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
        this.slidingWindowScript = new DefaultRedisScript<>(SLIDING_WINDOW_SCRIPT, Long.class);
        this.tokenBucketScript = new DefaultRedisScript<>(TOKEN_BUCKET_SCRIPT, Long.class);
    }

    /**
     * @return true 允许；false 触发限流
     */
    public boolean trySlidingWindow(String key, int limit, int windowSeconds) {
        long now = System.currentTimeMillis();
        Long result = execute(slidingWindowScript, List.of(key),
                String.valueOf(now), String.valueOf(windowSeconds * 1000L),
                String.valueOf(limit), String.valueOf(now) + ":" + Math.random());
        return Long.valueOf(1L).equals(result);
    }

    public boolean tryTokenBucket(String key, int capacity, double refillPerSecond) {
        Long result = execute(tokenBucketScript, List.of(key),
                String.valueOf(capacity), String.valueOf(refillPerSecond),
                String.valueOf(System.currentTimeMillis() / 1000.0));
        return Long.valueOf(1L).equals(result);
    }

    Long execute(DefaultRedisScript<Long> script, List<String> keys, Object... args) {
        return redis.execute(script, keys, args);
    }
}

