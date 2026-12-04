package com.campuslearn.recommend.service;

import com.campuslearn.ai.config.RecommendRerankProperties;
import com.campuslearn.course.api.CourseRecommendApi.RecommendCourse;
import com.campuslearn.recommend.enums.ReasonType;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 推荐解释缓存单测（G5 MAJ-01 修复 / D-M3-04 v1.5.2 异步缓存语义）。
 *
 * <p>锁定：key 按 userId/scene/courseId/items 集合隔离；JSON 读写与 TTL；Redis 故障 fail-open；
 * 防抖 SETNX；缓存 ranking 应用需与当前 items 集合完全一致。
 */
class RecommendExplainCacheTest {

    private static final long USER_ID = 10001L;

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOperations;
    private RecommendExplainCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOperations);
        cache = new RecommendExplainCache(redis, new ObjectMapper(), properties());
    }

    @Test
    @DisplayName("key 隔离：用户/场景/courseId/items 变化均产生不同 key；items 顺序无关")
    void keyIsScopedAndOrderInsensitive() {
        String base = cache.key(USER_ID, RecommendScene.HOME, null, List.of(1L, 2L, 3L));

        assertThat(base).startsWith("recommend:explain:10001:HOME:0:");
        assertThat(cache.key(USER_ID, RecommendScene.HOME, null, List.of(3L, 1L, 2L))).isEqualTo(base);
        assertThat(cache.key(USER_ID + 1, RecommendScene.HOME, null, List.of(1L, 2L, 3L))).isNotEqualTo(base);
        assertThat(cache.key(USER_ID, RecommendScene.LEARNING, null, List.of(1L, 2L, 3L))).isNotEqualTo(base);
        assertThat(cache.key(USER_ID, RecommendScene.COURSE_DETAIL, 20001L, List.of(1L, 2L, 3L)))
                .isNotEqualTo(base);
        assertThat(cache.key(USER_ID, RecommendScene.HOME, null, List.of(1L, 2L))).isNotEqualTo(base);
        assertThat(cache.key(USER_ID, RecommendScene.HOME, null, List.of(1L, 2L, 4L))).isNotEqualTo(base);
    }

    @Test
    @DisplayName("命中：解析 ranking/explanation；空解释视为未命中")
    void getParsesCachedExplain() {
        String key = cache.key(USER_ID, RecommendScene.HOME, null, List.of(1L, 2L));
        when(valueOperations.get(key)).thenReturn(
                "{\"ranking\":[2,1],\"explanation\":\"按学习目标排序\"}");

        Optional<RecommendExplainCache.CachedExplain> cached = cache.get(key);

        assertThat(cached).isPresent();
        assertThat(cached.get().ranking()).containsExactly(2L, 1L);
        assertThat(cached.get().explanation()).isEqualTo("按学习目标排序");

        when(valueOperations.get("blank")).thenReturn("{\"ranking\":[2,1],\"explanation\":\"\"}");
        assertThat(cache.get("blank")).isEmpty();
    }

    @Test
    @DisplayName("失败 fail-open：Redis 异常/非法 JSON 返回未命中，不抛出")
    void getFailsOpen() {
        when(valueOperations.get(anyString()))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        assertThat(cache.get("k")).isEmpty();

        doReturn("not-json").when(valueOperations).get(anyString());
        assertThat(cache.get("k")).isEmpty();
    }

    @Test
    @DisplayName("写入：带 TTL 的 JSON；Redis 异常返回 false 不抛出")
    void putWritesWithTtlAndFailsOpen() throws Exception {
        String json = new ObjectMapper().writeValueAsString(
                new RecommendExplainCache.CachedExplain(List.of(2L, 1L), "解释"));

        assertThat(cache.put("k", new RecommendExplainCache.CachedExplain(List.of(2L, 1L), "解释")))
                .isTrue();
        verify(valueOperations).set(eq("k"), eq(json), eq(Duration.ofSeconds(300)));

        doThrow(new RedisConnectionFailureException("redis down"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        assertThat(cache.put("k", new RecommendExplainCache.CachedExplain(List.of(1L), "解释"))).isFalse();
    }

    @Test
    @DisplayName("防抖锁：SETNX 成功=true；Redis 异常=false（跳过异步，fail-open 到规则结果）")
    void submitLock() {
        when(valueOperations.setIfAbsent(eq("k:submit"), eq("1"), eq(Duration.ofSeconds(10))))
                .thenReturn(true);
        assertThat(cache.tryAcquireSubmitLock("k")).isTrue();

        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        assertThat(cache.tryAcquireSubmitLock("k2")).isFalse();
    }

    @Test
    @DisplayName("applyRanking：集合完全一致才重排；越界/重复/数量不一致视为未命中")
    void applyRankingValidatesSet() {
        List<ScoredCourse> items = items(1L, 2L, 3L);

        Optional<List<ScoredCourse>> reordered = RecommendExplainCache.applyRanking(items, List.of(3L, 1L, 2L));
        assertThat(reordered).isPresent();
        assertThat(reordered.get()).extracting(item -> item.course().courseId())
                .containsExactly(3L, 1L, 2L);

        assertThat(RecommendExplainCache.applyRanking(items, List.of(1L, 2L))).isEmpty();
        assertThat(RecommendExplainCache.applyRanking(items, List.of(1L, 2L, 99L))).isEmpty();
        assertThat(RecommendExplainCache.applyRanking(items, List.of(1L, 1L, 2L))).isEmpty();
        assertThat(RecommendExplainCache.applyRanking(items, List.of())).isEmpty();
    }

    // ------------------------------------------------------------------ helpers

    private static RecommendRerankProperties properties() {
        return new RecommendRerankProperties(true, 3000, 10, 300, 10,
                new RecommendRerankProperties.AsyncExecutor(2, 16),
                null);
    }

    private static List<ScoredCourse> items(Long... courseIds) {
        return java.util.Arrays.stream(courseIds)
                .map(courseId -> {
                    RecommendCourse course = new RecommendCourse(courseId, "课程" + courseId, null, 0,
                            "backend", "软件工程", List.of("java"), 10);
                    return new ScoredCourse(course, 0.9d, 0.0d, 0.0d, 0.0d, 0.0d,
                            ReasonType.RULE_TAG, "reason");
                })
                .toList();
    }
}
