package com.campuslearn.course.cache;

import com.campuslearn.course.vo.CourseDetailVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 课程详情 Redis 缓存：key {@code course:detail:{id}}，TTL 默认 300s；
 * 写操作后主动失效（先更新 DB 再删缓存）。
 *
 * <p>注意：只缓存"公开可见"的详情快照；隐藏课程的可见性判断不能依赖缓存。
 */
@Slf4j
@Component
public class RedisCourseCache implements CourseCache {

    static final String KEY_PREFIX = "course:detail:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public RedisCourseCache(StringRedisTemplate redis, ObjectMapper objectMapper,
                            @Value("${app.cache.course-detail-ttl-seconds:300}") long ttlSeconds) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    @Override
    public Optional<CourseDetailVO> getDetail(long courseId) {
        String json = redis.opsForValue().get(key(courseId));
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(json, CourseDetailVO.class));
        } catch (Exception e) {
            log.warn("课程详情缓存解析失败，降级回源 db：courseId={}", courseId);
            return Optional.empty();
        }
    }

    @Override
    public void putDetail(CourseDetailVO detail) {
        try {
            redis.opsForValue().set(key(detail.courseId()), objectMapper.writeValueAsString(detail), ttl);
        } catch (Exception e) {
            log.warn("课程详情写缓存失败（不影响主流程）：courseId={}", detail.courseId());
        }
    }

    @Override
    public void evictDetail(long courseId) {
        redis.delete(key(courseId));
    }

    private String key(long courseId) {
        return KEY_PREFIX + courseId;
    }
}
