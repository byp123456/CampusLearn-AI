package com.campuslearn.common.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 会话令牌服务：opaque token（UUID）存 Redis，TTL 默认 7200s（契约 §3.2）。
 *
 * <p>key 规范：{@code auth:token:{token}} → SessionInfo JSON；{@code auth:uid:{userId}} → token 集合，
 * 用于冻结/注销时批量吊销，保证 403/2003 即时生效。
 */
@Service
public class SessionTokenService {

    public static final String TOKEN_KEY_PREFIX = "auth:token:";
    public static final String USER_TOKENS_KEY_PREFIX = "auth:uid:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public SessionTokenService(StringRedisTemplate redis,
                               ObjectMapper objectMapper,
                               @Value("${app.session.ttl-seconds:7200}") long ttlSeconds) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    /**
     * 创建会话并返回 opaque token。
     */
    public String createSession(long userId, String role, String status) {
        String token = UUID.randomUUID().toString().replace("-", "");
        SessionInfo info = new SessionInfo(userId, role, status);
        redis.opsForValue().set(tokenKey(token), writeJson(info), ttl);
        String userKey = userTokensKey(userId);
        redis.opsForSet().add(userKey, token);
        redis.expire(userKey, ttl);
        return token;
    }

    public Optional<SessionInfo> getSession(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String json = redis.opsForValue().get(tokenKey(token));
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(json, SessionInfo.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("会话数据损坏，token 前缀=" + token.substring(0, 8), e);
        }
    }

    /**
     * 登出：删除当前 token。
     */
    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        Optional<SessionInfo> session = getSession(token);
        redis.delete(tokenKey(token));
        session.ifPresent(info -> redis.opsForSet().remove(userTokensKey(info.userId()), token));
    }

    /**
     * 冻结/注销：吊销该用户全部会话。
     */
    public void revokeAll(long userId) {
        String userKey = userTokensKey(userId);
        Set<String> tokens = redis.opsForSet().members(userKey);
        if (tokens != null && !tokens.isEmpty()) {
            tokens.forEach(token -> redis.delete(tokenKey(token)));
        }
        redis.delete(userKey);
    }

    public Duration ttl() {
        return ttl;
    }

    private String tokenKey(String token) {
        return TOKEN_KEY_PREFIX + token;
    }

    private String userTokensKey(long userId) {
        return USER_TOKENS_KEY_PREFIX + userId;
    }

    private String writeJson(SessionInfo info) {
        try {
            return objectMapper.writeValueAsString(info);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("会话序列化失败", e);
        }
    }
}
