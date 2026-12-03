package com.campuslearn.ai.internal.health;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Redis 健康探测：{@code PING}（低置信缓存/nonce 去重依赖 Redis）。
 */
@Slf4j
@Component
public class RedisHealthProbe {

    private final RedisConnectionFactory connectionFactory;

    public RedisHealthProbe(RedisConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public ComponentHealth check() {
        RedisConnection connection = connectionFactory.getConnection();
        try {
            String pong = connection.ping();
            if ("PONG".equalsIgnoreCase(pong)) {
                return ComponentHealth.up();
            }
            log.warn("redis health probe: unexpected PING response={}", pong);
            return ComponentHealth.down();
        } finally {
            connection.close();
        }
    }
}
