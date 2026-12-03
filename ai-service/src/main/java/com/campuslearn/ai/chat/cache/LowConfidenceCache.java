package com.campuslearn.ai.chat.cache;

import com.campuslearn.ai.chat.quality.QuerySanitizer;
import com.campuslearn.ai.config.AiProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 低置信兜底 Redis 缓存（T2.7；M2 G5 MAJ-06 修复：无 courseId 时按可访问课程范围隔离；Spec §8.4 / §10 AC-M2-06 / AGENTS §6.1）。
 *
 * <p>Key 规则（M2 G5 MAJ-06）：
 * <ul>
 *   <li>指定课程：{@code ai:lowconf:{courseId}:{sha256(normalized question)}}（保持 T2.7 口径不变）；</li>
 *   <li>未指定课程：{@code ai:lowconf:global:{scopeHash}:{sha256(normalized question)}}，其中
 *       {@code scopeHash = sha256(sorted(distinct(accessibleCourseIds)) 逗号连接).substring(0,16)}；
 *       只有「同一可访问范围 + 同一问题」才命中，不同范围不共享。</li>
 * </ul>
 *
 * <p><b>为什么 </b>：未指定 courseId 时，兜底 FAQ 是按该用户 {@code accessibleCourseIds} 选出的课程级 FAQ；
 * 若仍用全局 key，可访问范围不同的两个用户会共享同一条兜底（跨课程内容越界/错误兜底）。把可访问范围纳入
 * key 后，缓存内容与选择 FAQ 的范围一致（FAQ 为课程级运营内容，非个人数据；scopeHash 为 16 hex 截断，不可逆）。
 *
 * <p>规则：
 * <ul>
 *   <li>TTL：{@code app.ai.lowconf-cache-ttl-seconds}（默认 600s），只使用 GET/SETEX（Redis 3.2 兼容，D-M1-20）；</li>
 *   <li>值：{@link LowConfidenceCacheEntry} JSON（Jackson record）；</li>
 *   <li>只缓存<b>低置信兜底响应</b>（阈值失败/检索失败导致的 FAQ/NONE），由 ChatService 决定何时写入；</li>
 *   <li>Redis 故障（连接/序列化异常）<b>只记 warn 不打断答疑</b>：读失败视为未命中，写失败忽略；</li>
 *   <li>开关 {@code app.ai.lowconf-cache-enabled=false} 时读写均跳过（不触达 Redis）。</li>
 * </ul>
 */
@Slf4j
@Component
public class LowConfidenceCache {

    /** 缓存 key 前缀。 */
    public static final String KEY_PREFIX = "ai:lowconf:";
    /** 无 courseId 时使用的作用域前缀（完整作用域为 {@code global:{scopeHash}}）。 */
    public static final String GLOBAL_SCOPE = "global";
    /** 可访问课程范围哈希截断长度（16 hex = 64 bit，跨课程隔离足够且 key 简短）。 */
    public static final int SCOPE_HASH_HEX_LENGTH = 16;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final AiProperties aiProperties;

    public LowConfidenceCache(StringRedisTemplate redisTemplate,
                              ObjectMapper objectMapper,
                              AiProperties aiProperties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.aiProperties = aiProperties;
    }

    /** 缓存开关（默认开启）。 */
    public boolean isEnabled() {
        return aiProperties.isLowconfCacheEnabled();
    }

    /** 读取低置信兜底缓存；未命中/损坏/Redis 异常/开关关闭均返回 {@link Optional#empty()}。 */
    public Optional<LowConfidenceCacheEntry> get(Long courseId, List<Long> accessibleCourseIds, String question) {
        if (!isEnabled()) {
            return Optional.empty();
        }
        long ttl = aiProperties.getLowconfCacheTtlSeconds();
        if (ttl <= 0) {
            return Optional.empty();
        }
        String key = buildKey(courseId, accessibleCourseIds, question);
        String scope = scope(courseId, accessibleCourseIds);
        String json;
        try {
            json = redisTemplate.opsForValue().get(key);
        } catch (RuntimeException e) {
            log.warn("lowconf cache get failed scope={} error={}", scope, e.getClass().getSimpleName());
            return Optional.empty();
        }
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            LowConfidenceCacheEntry entry = objectMapper.readValue(json, LowConfidenceCacheEntry.class);
            if (entry == null || entry.fallbackType() == null || entry.answer() == null
                    || entry.confidence() == null) {
                log.warn("lowconf cache value invalid scope={} error=required_field_missing", scope);
                return Optional.empty();
            }
            return Optional.of(entry);
        } catch (JsonProcessingException e) {
            // 序列化异常（缓存值损坏/格式演进）→ 当作未命中，不打断答疑
            log.warn("lowconf cache deserialize failed scope={} error={}",
                    scope, e.getClass().getSimpleName());
            return Optional.empty();
        } catch (RuntimeException e) {
            log.warn("lowconf cache read failed scope={} error={}", scope, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 写入低置信兜底缓存（仅 ChatService 低置信首次路径调用）；Redis 异常只记 warn。 */
    public void put(Long courseId, List<Long> accessibleCourseIds, String question,
                    LowConfidenceCacheEntry entry) {
        if (!isEnabled() || entry == null) {
            return;
        }
        long ttl = aiProperties.getLowconfCacheTtlSeconds();
        if (ttl <= 0) {
            return;
        }
        String key = buildKey(courseId, accessibleCourseIds, question);
        String scope = scope(courseId, accessibleCourseIds);
        String json;
        try {
            json = objectMapper.writeValueAsString(entry);
        } catch (JsonProcessingException e) {
            log.warn("lowconf cache serialize failed scope={} error={}",
                    scope, e.getClass().getSimpleName());
            return;
        } catch (RuntimeException e) {
            log.warn("lowconf cache serialize failed scope={} error={}",
                    scope, e.getClass().getSimpleName());
            return;
        }
        try {
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(ttl));
        } catch (RuntimeException e) {
            log.warn("lowconf cache put failed scope={} ttlSeconds={} error={}",
                    scope, ttl, e.getClass().getSimpleName());
        }
    }

    /**
     * 缓存 key：
     * {@code ai:lowconf:{courseId}:{sha256(normalized question)}} 或
     * {@code ai:lowconf:global:{scopeHash}:{sha256(normalized question)}}。
     */
    public static String buildKey(Long courseId, List<Long> accessibleCourseIds, String question) {
        return KEY_PREFIX + scope(courseId, accessibleCourseIds) + ":"
                + QuerySanitizer.hash(QuerySanitizer.normalize(question));
    }

    /**
     * 缓存作用域：courseId 非空 → courseId；否则 {@code global:{scopeHash}}（可访问范围归一化哈希）。
     */
    public static String scope(Long courseId, List<Long> accessibleCourseIds) {
        return courseId == null
                ? GLOBAL_SCOPE + ":" + scopeHash(accessibleCourseIds)
                : String.valueOf(courseId);
    }

    /**
     * 可访问课程范围哈希：排序去重后的 courseId 逗号连接 → sha256 → 前 {@value #SCOPE_HASH_HEX_LENGTH} 位小写 hex。
     *
     * <p>归一化保证 {@code [2,1]} 与 {@code [1,2,1]} 视为同一范围；null/空集合归一化为空串哈希（防御，
     * 正常请求由 ChatService 参数校验保证非空）。
     */
    public static String scopeHash(List<Long> accessibleCourseIds) {
        String canonical = accessibleCourseIds == null
                ? ""
                : accessibleCourseIds.stream()
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .map(String::valueOf)
                        .collect(Collectors.joining(","));
        return QuerySanitizer.hash(canonical).substring(0, SCOPE_HASH_HEX_LENGTH);
    }
}
