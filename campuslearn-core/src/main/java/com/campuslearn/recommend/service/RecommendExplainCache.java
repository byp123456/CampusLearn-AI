package com.campuslearn.recommend.service;

import com.campuslearn.ai.config.RecommendRerankProperties;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.scorer.RecommendScorer.ScoredCourse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 推荐“重排解释”Redis 缓存（G5 MAJ-01 修复 / D-M3-04 v1.5.2 异步缓存语义）。
 *
 * <p>key 形如
 * {@code recommend:explain:{userId}:{scene}:{courseId|0}:{sha256(排序后的 item courseId 列表)}}：
 * <ul>
 *   <li>按用户/场景/当前课程/候选集合隔离：items 变化（换页、下架、排序变化）自动 miss；</li>
 *   <li>value 为 {@link CachedExplain} JSON（ranking + explanation），TTL
 *       {@code app.ai.recommend.explain-cache-ttl-seconds}（默认 300s）；</li>
 *   <li>Redis 不可用/序列化失败一律<b>fail-open</b>：读返回空、写返回 false（主响应仍是规则结果，不报错）；</li>
 *   <li>防抖锁 {@code :submit}（SETNX + TTL {@code dedupe-seconds}）：同 key 短时重复请求不重复提交 AI 调用。</li>
 * </ul>
 */
@Slf4j
@Component
public class RecommendExplainCache {

    static final String KEY_PREFIX = "recommend:explain:";
    private static final String SUBMIT_LOCK_SUFFIX = ":submit";
    private static final char SEPARATOR = ':';
    private static final String ID_SEPARATOR = ",";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;
    private final Duration dedupeTtl;

    public RecommendExplainCache(StringRedisTemplate redis, ObjectMapper objectMapper,
                                 RecommendRerankProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofSeconds(properties.explainCacheTtlSeconds());
        this.dedupeTtl = Duration.ofSeconds(properties.dedupeSeconds());
    }

    /**
     * 生成解释缓存 key（userId/scene/courseId + 候选集合摘要）。
     *
     * @param userId    用户 ID
     * @param scene     场景
     * @param courseId  详情场景当前课程（可为 null，key 用 0 占位）
     * @param courseIds 本次规则 items 的 courseId（顺序无关）
     */
    public String key(long userId, RecommendScene scene, Long courseId, List<Long> courseIds) {
        long normalizedCourseId = courseId == null ? 0L : courseId;
        return KEY_PREFIX + userId + SEPARATOR + scene.name() + SEPARATOR
                + normalizedCourseId + SEPARATOR + digest(courseIds);
    }

    /** 读取缓存解释；未命中/非法/异常一律 {@link Optional#empty()}（fail-open）。 */
    public Optional<CachedExplain> get(String key) {
        try {
            String json = redis.opsForValue().get(key);
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            CachedExplain cached = objectMapper.readValue(json, CachedExplain.class);
            if (cached == null || cached.ranking() == null || cached.ranking().isEmpty()
                    || cached.explanation() == null || cached.explanation().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(cached);
        } catch (Exception e) {
            log.warn("recommend explain cache read failed (fail-open) traceId={} error={}",
                    TraceContext.currentTraceId(), e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 写入缓存解释；失败只 warn（不影响主响应/异步任务）。 */
    public boolean put(String key, CachedExplain cached) {
        if (key == null || cached == null) {
            return false;
        }
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(cached), ttl);
            return true;
        } catch (Exception e) {
            log.warn("recommend explain cache write failed (fail-open) traceId={} error={}",
                    TraceContext.currentTraceId(), e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 尝试获取“异步提交防抖锁”（Redis SETNX + TTL）：true=可以提交，false=已有在途任务或 Redis 不可用。
     *
     * <p>Redis 不可用时返回 false：解释无处可写，且避免打爆 AI（fail-open 到规则结果）。
     */
    public boolean tryAcquireSubmitLock(String key) {
        if (key == null) {
            return false;
        }
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(key + SUBMIT_LOCK_SUFFIX, "1", dedupeTtl);
            return Boolean.TRUE.equals(acquired);
        } catch (Exception e) {
            log.warn("recommend explain dedupe lock failed, skip async rerank traceId={} error={}",
                    TraceContext.currentTraceId(), e.getClass().getSimpleName());
            return false;
        }
    }

    /** 删除缓存 key（测试/排障用）。 */
    public void evict(String key) {
        try {
            redis.delete(key);
        } catch (Exception e) {
            log.debug("recommend explain cache evict failed key={} error={}", key, e.getClass().getSimpleName());
        }
    }

    /**
     * 把缓存的 ranking 应用到当前规则 items：要求 ranking 与 items 的 courseId 集合完全一致（无重复/无越界），
     * 否则返回 {@link Optional#empty()}（视为 miss，保留规则顺序）。
     */
    public static Optional<List<ScoredCourse>> applyRanking(List<ScoredCourse> items, List<Long> ranking) {
        if (items == null || items.isEmpty() || ranking == null || ranking.isEmpty()
                || ranking.size() != items.size()) {
            return Optional.empty();
        }
        Map<Long, ScoredCourse> byCourseId = new HashMap<>();
        for (ScoredCourse item : items) {
            byCourseId.put(item.course().courseId(), item);
        }
        List<ScoredCourse> reordered = new ArrayList<>(items.size());
        List<Long> seen = new ArrayList<>(ranking.size());
        for (Long courseId : ranking) {
            if (courseId == null || !byCourseId.containsKey(courseId) || seen.contains(courseId)) {
                return Optional.empty();
            }
            seen.add(courseId);
            reordered.add(byCourseId.get(courseId));
        }
        return Optional.of(List.copyOf(reordered));
    }

    /** 候选列表摘要：排序后逗号拼接再 sha256（顺序无关，避免同集合不同顺序重复缓存）。 */
    static String digest(List<Long> courseIds) {
        List<Long> sorted = new ArrayList<>(courseIds == null ? List.of() : courseIds);
        sorted.sort(Comparator.naturalOrder());
        StringBuilder builder = new StringBuilder(sorted.size() * 8);
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) {
                builder.append(ID_SEPARATOR);
            }
            builder.append(sorted.get(i));
        }
        return sha256Hex(builder.toString());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // JDK 必然支持 SHA-256；兜底返回原串（仅理论分支，不影响主流程）
            return value;
        }
    }

    /**
     * 缓存值：LLM 重排后的 courseId 顺序 + 一句解释。
     *
     * @param ranking     重排后的完整候选顺序（与请求 key 的候选集合一致）
     * @param explanation AI 解释（非空才写缓存）
     */
    public record CachedExplain(List<Long> ranking, String explanation) {

        public CachedExplain {
            ranking = ranking == null ? List.of() : List.copyOf(ranking);
        }
    }
}
