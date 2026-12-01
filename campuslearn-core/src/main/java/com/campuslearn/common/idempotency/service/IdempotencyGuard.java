package com.campuslearn.common.idempotency.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 下单幂等的 Redis 快速预判（DB 为权威）：同 Key 短时间重复到达时直接判定并发冲突。
 */
@Component
public class IdempotencyGuard {

    private static final String KEY_PREFIX = "order:idem:";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public IdempotencyGuard(StringRedisTemplate redis,
                            @Value("${app.idempotency.redis-ttl-seconds:60}") long ttlSeconds) {
        this.redis = redis;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    /**
     * @return true 表示首次占用；false 表示同 Key 请求仍在进行中
     */
    public boolean tryAcquire(String key) {
        Boolean acquired = redis.opsForValue().setIfAbsent(KEY_PREFIX + key, "1", ttl);
        return Boolean.TRUE.equals(acquired);
    }

    public void release(String key) {
        redis.delete(KEY_PREFIX + key);
    }
}
