package com.campuslearn.ai.chat.cache;

import com.campuslearn.ai.chat.api.dto.ChatFaqItem;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.fallback.FallbackType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 低置信 Redis 缓存单测（不依赖真实 Redis；真实 Redis 行为由
 * {@link com.campuslearn.ai.chat.LowConfidenceCacheIntegrationTest} 覆盖）。
 *
 * <p>覆盖（M2 G5 MAJ-06 修复后）：
 * <ul>
 *   <li>有 courseId：key 仍为 {@code ai:lowconf:{courseId}:{sha256(normalized question)}}（T2.7 口径不变）；</li>
 *   <li>无 courseId：key 为 {@code ai:lowconf:global:{scopeHash}:{sha256(normalized question)}}，
 *       scopeHash = sha256(sorted distinct accessibleCourseIds) 前 16 hex；同一问题不同可访问范围 key 不同、不共享；</li>
 *   <li>问题归一化、TTL 来自配置（默认 600s，仅 GET/SETEX）、JSON 往返；</li>
 *   <li>Redis 连接/序列化异常只降级不抛（缓存不可用不打断答疑）、开关关闭时不触达 Redis。</li>
 * </ul>
 */
class LowConfidenceCacheTest {

    private static final long COURSE_ID = 20001L;
    private static final long OTHER_COURSE_ID = 20002L;
    private static final List<Long> ACCESSIBLE = List.of(COURSE_ID, OTHER_COURSE_ID);
    private static final List<Long> OTHER_ACCESSIBLE = List.of(COURSE_ID);
    private static final String QUESTION = "  Spring   Boot 自动配置 原理  ";

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private ObjectMapper objectMapper;
    private AiProperties aiProperties;
    private LowConfidenceCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        objectMapper = new ObjectMapper();
        aiProperties = new AiProperties();
        aiProperties.setLowconfCacheTtlSeconds(600L);
        cache = new LowConfidenceCache(redisTemplate, objectMapper, aiProperties);
    }

    @Test
    @DisplayName("key（courseId）：ai:lowconf:{courseId}:{sha256(归一化问题)}，课程作用域不掺 scopeHash")
    void buildKeyWithCourseIdUsesCourseScope() {
        String key = LowConfidenceCache.buildKey(COURSE_ID, ACCESSIBLE, QUESTION);
        assertTrue(key.startsWith(LowConfidenceCache.KEY_PREFIX + COURSE_ID + ":"), "key=" + key);
        String hash = key.substring((LowConfidenceCache.KEY_PREFIX + COURSE_ID + ":").length());
        assertTrue(hash.matches("[0-9a-f]{64}"), "哈希必须为裸 64 位小写 hex: " + hash);
        // 归一化后的问题相同 → key 相同（trim/折叠空白/大小写）
        assertEquals(key, LowConfidenceCache.buildKey(
                COURSE_ID, OTHER_ACCESSIBLE, "spring boot 自动配置 原理"));
        assertEquals(key, LowConfidenceCache.buildKey(
                COURSE_ID, List.of(OTHER_COURSE_ID), "  spring   boot\t自动配置\n原理 "));
        // 有 courseId 时 key 与可访问范围无关（courseId 已限定作用域）
        assertEquals(key, LowConfidenceCache.buildKey(COURSE_ID, null, QUESTION));
    }

    @Test
    @DisplayName("key（无 courseId）：ai:lowconf:global:{scopeHash 16hex}:{sha256(归一化问题)}，范围不同 key 不同")
    void buildKeyWithoutCourseIdUsesScopeHash() {
        String key = LowConfidenceCache.buildKey(null, ACCESSIBLE, QUESTION);
        String prefix = LowConfidenceCache.KEY_PREFIX + LowConfidenceCache.GLOBAL_SCOPE + ":";
        assertTrue(key.startsWith(prefix), "key=" + key);
        String rest = key.substring(prefix.length());
        // {scopeHash 16hex}:{questionHash 64hex}
        assertTrue(rest.matches("[0-9a-f]{16}:[0-9a-f]{64}"), "global key 必须为 global:{16hex}:{64hex}: " + key);

        // 不同可访问范围 → 不同 key（G5 MAJ-06：不同 scope 不共享缓存）
        String otherScopeKey = LowConfidenceCache.buildKey(null, OTHER_ACCESSIBLE, QUESTION);
        assertNotEquals(key, otherScopeKey, "不同可访问范围必须使用不同缓存 key");
        assertFalse(otherScopeKey.startsWith(key));

        // 同一范围、问题归一化后相同 → key 相同
        assertEquals(key, LowConfidenceCache.buildKey(
                null, List.of(OTHER_COURSE_ID, COURSE_ID), "spring boot 自动配置 原理"));
    }

    @Test
    @DisplayName("scopeHash：排序+去重后 sha256 前 16 hex；与顺序/重复无关，与课程集合相关")
    void scopeHashNormalizesAndSeparatesAccessibleScopes() {
        String hash = LowConfidenceCache.scopeHash(ACCESSIBLE);
        assertTrue(hash.matches("[0-9a-f]{16}"), "scopeHash 必须为 16 位小写 hex: " + hash);
        assertEquals(hash, LowConfidenceCache.scopeHash(List.of(OTHER_COURSE_ID, COURSE_ID)));
        assertEquals(hash, LowConfidenceCache.scopeHash(List.of(COURSE_ID, OTHER_COURSE_ID, COURSE_ID)));

        assertNotEquals(hash, LowConfidenceCache.scopeHash(OTHER_ACCESSIBLE), "范围不同 scopeHash 必须不同");
        assertNotEquals(LowConfidenceCache.scopeHash(null), hash, "null 范围与显式范围必须不同");
        assertEquals(LowConfidenceCache.scopeHash(List.of()), LowConfidenceCache.scopeHash(null),
                "null/空范围归一化一致（防御）");
    }

    @Test
    @DisplayName("get：命中 → 反序列化 JSON 返回兜底响应（fallbackType/faqs/answer/confidence）")
    void getReturnsDeserializedEntry() throws Exception {
        LowConfidenceCacheEntry entry = new LowConfidenceCacheEntry(
                FallbackType.FAQ, "未找到可靠内容，建议联系教师。", new BigDecimal("0.12"),
                List.of(new ChatFaqItem(1L, "常见问题", "常见回答")));
        String key = LowConfidenceCache.buildKey(COURSE_ID, ACCESSIBLE, QUESTION);
        when(valueOperations.get(key)).thenReturn(objectMapper.writeValueAsString(entry));

        Optional<LowConfidenceCacheEntry> cached = cache.get(COURSE_ID, ACCESSIBLE, QUESTION);

        assertTrue(cached.isPresent());
        assertEquals(FallbackType.FAQ, cached.get().fallbackType());
        assertEquals("未找到可靠内容，建议联系教师。", cached.get().answer());
        assertEquals(0, new BigDecimal("0.12").compareTo(cached.get().confidence()));
        assertEquals(1, cached.get().faqs().size());
        assertEquals("常见问题", cached.get().faqs().get(0).question());
    }

    @Test
    @DisplayName("get（无 courseId）：按可访问范围 scope 读取；不同范围读不同 key（不串缓存）")
    void getWithoutCourseIdReadsScopedKey() {
        String scopedKey = LowConfidenceCache.buildKey(null, ACCESSIBLE, QUESTION);
        String otherKey = LowConfidenceCache.buildKey(null, OTHER_ACCESSIBLE, QUESTION);
        when(valueOperations.get(scopedKey)).thenReturn(null);

        assertTrue(cache.get(null, ACCESSIBLE, QUESTION).isEmpty());
        assertTrue(cache.get(null, OTHER_ACCESSIBLE, QUESTION).isEmpty());

        verify(valueOperations).get(scopedKey);
        verify(valueOperations).get(otherKey);
        verify(valueOperations, never()).get(eq(LowConfidenceCache.KEY_PREFIX + "global:" + QUESTION));
    }

    @Test
    @DisplayName("put：JSON 序列化 + SETEX（Duration 来自 app.ai.lowconf-cache-ttl-seconds），key 含 scope")
    void putWritesJsonWithConfiguredTtl() {
        LowConfidenceCacheEntry entry = new LowConfidenceCacheEntry(
                FallbackType.NONE, "未找到可靠内容，建议联系教师。", new BigDecimal("0.00"), List.of());

        cache.put(null, ACCESSIBLE, QUESTION, entry);

        String expectedKey = LowConfidenceCache.buildKey(null, ACCESSIBLE, QUESTION);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(expectedKey), json.capture(), eq(Duration.ofSeconds(600)));
        assertTrue(json.getValue().contains("\"fallbackType\":\"NONE\""), json.getValue());
        assertTrue(json.getValue().contains("\"answer\":\"未找到可靠内容，建议联系教师。\""), json.getValue());
    }

    @Test
    @DisplayName("get：JSON 损坏（序列化异常）→ 视为未命中，不抛")
    void corruptJsonTreatedAsMiss() {
        String key = LowConfidenceCache.buildKey(COURSE_ID, ACCESSIBLE, QUESTION);
        when(valueOperations.get(key)).thenReturn("{not-valid-json");

        assertTrue(cache.get(COURSE_ID, ACCESSIBLE, QUESTION).isEmpty());
    }

    @Test
    @DisplayName("get：Redis 连接异常 → 视为未命中，不抛（缓存故障不打断答疑）")
    void redisFailureOnGetTreatedAsMiss() {
        when(valueOperations.get(LowConfidenceCache.buildKey(COURSE_ID, ACCESSIBLE, QUESTION)))
                .thenThrow(new RedisConnectionFailureException("redis down"));

        assertDoesNotThrow(() -> cache.get(COURSE_ID, ACCESSIBLE, QUESTION));
        assertTrue(cache.get(COURSE_ID, ACCESSIBLE, QUESTION).isEmpty());
    }

    @Test
    @DisplayName("put：Redis 连接异常 → 只记 warn，不抛")
    void redisFailureOnPutSwallowed() {
        doThrow(new RedisConnectionFailureException("redis down"))
                .when(valueOperations).set(org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(Duration.class));

        assertDoesNotThrow(() -> cache.put(COURSE_ID, ACCESSIBLE, QUESTION, new LowConfidenceCacheEntry(
                FallbackType.FAQ, "兜底", new BigDecimal("0.10"), List.of())));
    }

    @Test
    @DisplayName("开关关闭：isEnabled=false 且不触达 Redis（读写均跳过）")
    void disabledSwitchSkipsRedis() {
        aiProperties.setLowconfCacheEnabled(false);

        assertFalse(cache.isEnabled());
        assertTrue(cache.get(COURSE_ID, ACCESSIBLE, QUESTION).isEmpty());
        assertTrue(cache.get(null, ACCESSIBLE, QUESTION).isEmpty());
        assertDoesNotThrow(() -> cache.put(null, ACCESSIBLE, QUESTION, new LowConfidenceCacheEntry(
                FallbackType.FAQ, "兜底", new BigDecimal("0.10"), List.of())));
        verifyNoInteractions(valueOperations);
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    @DisplayName("缓存值为低置信兜底响应 JSON：不含用户/会话/traceId 等敏感字段")
    void cachedJsonContainsOnlyFallbackFields() throws Exception {
        LowConfidenceCacheEntry entry = new LowConfidenceCacheEntry(
                FallbackType.FAQ, "未找到可靠内容，建议联系教师。", new BigDecimal("0.33"),
                List.of(new ChatFaqItem(2L, "Q", "A")));
        String json = objectMapper.writeValueAsString(entry);

        assertTrue(json.contains("fallbackType"));
        assertTrue(json.contains("faqs"));
        assertFalse(json.contains("traceId"));
        assertFalse(json.contains("userId"));
        assertFalse(json.contains("sessionId"));
        // 缓存只保存兜底响应（FAQ question 属兜底内容）；不保存用户原始 query 字段
        assertFalse(json.contains("\"query\""));
    }
}
