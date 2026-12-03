package com.campuslearn.ai.chat;

import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.chat.cache.LowConfidenceCache;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.7 低置信 Redis 缓存集成测试（真实 PG test 库 + 真实 Redis db1 + Fake Embedding/ChatModel，禁止外网/H2）。
 *
 * <p>覆盖 Spec §8.4/§10 AC-M2-06：低置信首次落缓存（有 courseId 用 courseId；无 courseId 用
 * {@code global:{sha256(sorted distinct accessibleCourseIds) 前16hex}}，TTL 600s 可配、仅 GET/SETEX）；
 * 重复 query 命中缓存直接返回兜底，**不再调用 RagRetriever/ChatModel**、不重复落库；正常回答不缓存；
 * 课程作用域隔离；归一化后的问题共享缓存；缓存命中与熔断器无耦合。
 *
 * <p>M2 G5 MAJ-06：无 courseId 时按可访问课程范围隔离——同一问题不同可访问范围不共享缓存
 * （避免把 A 用户可访问课程级的 FAQ 兜底返回给范围不同的 B 用户）；同一范围（顺序/重复无关）才命中。
 */
class LowConfidenceCacheIntegrationTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final long OTHER_COURSE = 20002L;
    private static final List<Long> ACCESSIBLE = List.of(COURSE, OTHER_COURSE);
    private static final long DOCUMENT_ID = 960000001L;
    private static final long OTHER_DOCUMENT_ID = 960000002L;
    private static final String TRACE_ID = "trace-lowconf-cache";

    @Autowired
    private ChatService chatService;
    @Autowired
    private AiProperties aiProperties;

    @Test
    @DisplayName("低置信首问：落缓存 + 落库；重复问命中缓存 → 不调 embedding/模型、不重复落库")
    void firstLowConfidenceCachesAndHitSkipsRetrievalAndModel() {
        insertUnrelatedChunk(COURSE, DOCUMENT_ID);
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "缓存兜底问题", "缓存兜底回答", true);
        String question = "无人机配送路径规划算法";

        ChatAnswerResponse first = chatService.chat(request(question, COURSE, TRACE_ID + "-first", "s1"));

        assertTrue(first.fallback());
        assertEquals(FallbackType.FAQ, first.fallbackType());
        assertEquals(1, embeddingModel.callCount(), "首次低置信仍需检索一次（判定低置信）");
        assertEquals(0, chatModel.callCount(), "低置信不得调用模型（AI-03）");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"), "首次低置信落库一次");

        String key = LowConfidenceCache.buildKey(COURSE, ACCESSIBLE, question);
        String json = stringRedisTemplate.opsForValue().get(key);
        assertNotNull(json, "低置信首次必须写入 Redis 缓存: " + key);
        assertTrue(json.contains("\"fallbackType\":\"FAQ\""), "缓存值为兜底响应 JSON: " + json);
        Long ttl = stringRedisTemplate.getExpire(key);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= aiProperties.getLowconfCacheTtlSeconds(),
                "TTL 必须来自 app.ai.lowconf-cache-ttl-seconds: " + ttl);

        ChatAnswerResponse hit = chatService.chat(request(question, COURSE, TRACE_ID + "-hit", "s2"));

        assertEquals(1, embeddingModel.callCount(), "缓存命中不得调用 RagRetriever/embedding");
        assertEquals(0, chatModel.callCount(), "缓存命中不得调用 ChatModel");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"), "缓存命中不得重复落库");
        assertTrue(hit.fallback(), "缓存命中仍返回兜底结构");
        assertEquals(FallbackType.FAQ, hit.fallbackType());
        assertEquals(first.answer(), hit.answer());
        assertEquals(0, first.confidence().compareTo(hit.confidence()), "缓存命中回显缓存 confidence");
        assertEquals(first.faqs(), hit.faqs(), "缓存命中回显缓存 FAQ");
        assertEquals("s2", hit.sessionId(), "缓存命中 sessionId 回显本次请求");
        assertTrue(hit.citations().isEmpty());
        assertNull(hit.model(), "缓存命中未调用模型，model=null");
        assertNull(hit.circuitState(), "缓存命中与熔断无关，circuitState=null");
        assertTrue(hit.latencyMs() >= 0, "latencyMs 按本次请求计时");
        // 缓存命中与熔断器解耦：不触发模型/embedding，也不改变熔断状态
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.chatState());
        assertEquals(CircuitBreaker.State.CLOSED, aiResilience.embeddingState());
    }

    @Test
    @DisplayName("正常回答不写低置信缓存（只缓存低置信兜底响应）")
    void normalAnswerIsNotCached() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "Spring Boot 文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "自动配置命中内容",
                TestEmbeddingModel.deterministicVector("Spring Boot 自动配置原理"));
        chatModel.respondWith("自动配置通过条件注解生效 [" + DOCUMENT_ID + "#0]。");

        ChatAnswerResponse response = chatService.chat(
                request("Spring Boot 自动配置原理", COURSE, TRACE_ID + "-normal", null));

        assertFalse(response.fallback());
        assertNull(response.circuitState());
        assertNull(stringRedisTemplate.opsForValue().get(
                        LowConfidenceCache.buildKey(COURSE, ACCESSIBLE, "Spring Boot 自动配置原理")),
                "正常回答不得写入低置信缓存");
        assertEquals(0, countRows("SELECT COUNT(*) FROM low_confidence_queries"),
                "正常回答不落低置信质量数据");
    }

    @Test
    @DisplayName("问题归一化：trim/折叠空白/大小写不同的同一问题共享缓存（不重复检索）")
    void normalizedQuestionVariantsShareCache() {
        insertUnrelatedChunk(COURSE, DOCUMENT_ID);
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "归一化 FAQ", "归一化回答", true);

        ChatAnswerResponse first = chatService.chat(
                request("Spring   Boot 自动配置 原理", COURSE, TRACE_ID + "-norm-1", null));
        ChatAnswerResponse second = chatService.chat(
                request("  spring boot   自动配置 原理 ", COURSE, TRACE_ID + "-norm-2", null));

        assertTrue(first.fallback());
        assertTrue(second.fallback());
        assertEquals(1, embeddingModel.callCount(), "归一化后命中同一缓存 key，不得重复 embedding");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"), "归一化命中不重复落库");
        assertEquals(first.answer(), second.answer());
    }

    @Test
    @DisplayName("课程作用域：同一问题不同 courseId 使用不同缓存 key（不互相命中）")
    void courseScopeSeparatesCacheEntries() {
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局 FAQ", "全局回答", true);
        String question = "缓存作用域问题";
        List<Long> accessible = List.of(COURSE, OTHER_COURSE);

        ChatAnswerResponse first = chatService.chat(
                request(question, COURSE, accessible, TRACE_ID + "-scope-1", null));
        ChatAnswerResponse second = chatService.chat(
                request(question, OTHER_COURSE, accessible, TRACE_ID + "-scope-2", null));

        assertTrue(first.fallback());
        assertTrue(second.fallback());
        assertEquals(2, embeddingModel.callCount(), "不同课程作用域必须各自检索（不跨课程命中）");
        assertEquals(2, countRows("SELECT COUNT(*) FROM low_confidence_queries"), "两个课程各自首次落库");
        assertNotNull(stringRedisTemplate.opsForValue().get(
                LowConfidenceCache.buildKey(COURSE, accessible, question)));
        assertNotNull(stringRedisTemplate.opsForValue().get(
                LowConfidenceCache.buildKey(OTHER_COURSE, accessible, question)));
    }

    @Test
    @DisplayName("无 courseId：key 为 global:{scopeHash}；同一范围命中、不同范围不共享（G5 MAJ-06 跨课程泄露修复）")
    void globalScopeIsolatedByAccessibleScope() {
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局 FAQ", "全局回答", true);
        String question = "全局作用域问题";

        ChatAnswerResponse first = chatService.chat(
                request(question, null, List.of(COURSE), TRACE_ID + "-global-1", null));
        assertTrue(first.fallback());
        String firstKey = LowConfidenceCache.buildKey(null, List.of(COURSE), question);
        assertTrue(firstKey.startsWith(LowConfidenceCache.KEY_PREFIX + LowConfidenceCache.GLOBAL_SCOPE + ":"),
                "无 courseId 必须使用 ai:lowconf:global:{scopeHash}:* key: " + firstKey);
        assertNotNull(stringRedisTemplate.opsForValue().get(firstKey), "低置信首次必须写入范围化缓存 key");

        // 同一问题、同一可访问范围 → 命中缓存，不重复检索/落库
        ChatAnswerResponse hit = chatService.chat(
                request(question, null, List.of(COURSE), TRACE_ID + "-global-2", null));
        assertTrue(hit.fallback());
        assertEquals(1, embeddingModel.callCount(), "同一可访问范围缓存命中不重复检索");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"));

        // 同一问题、不同可访问范围 → 不同 key，不共享（必须重新检索/落库；防止跨课程 FAQ 泄露）
        ChatAnswerResponse otherScope = chatService.chat(
                request(question, null, List.of(COURSE, OTHER_COURSE), TRACE_ID + "-global-3", null));
        assertTrue(otherScope.fallback());
        assertEquals(2, embeddingModel.callCount(), "不同可访问范围不得共享低置信缓存（G5 MAJ-06）");
        assertEquals(2, countRows("SELECT COUNT(*) FROM low_confidence_queries"));
        String otherKey = LowConfidenceCache.buildKey(null, List.of(COURSE, OTHER_COURSE), question);
        assertNotEquals(firstKey, otherKey, "不同 scope 必须不同 key");
        assertNotNull(stringRedisTemplate.opsForValue().get(otherKey), "新范围首次低置信写入自己的 key");
    }

    @Test
    @DisplayName("无 courseId：同一可访问范围顺序/重复不影响 scopeHash（[A,B] 与 [B,A,A] 命中同一缓存）")
    void globalScopeNormalizesAccessibleCourseOrder() {
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局 FAQ", "全局回答", true);
        String question = "作用域归一化问题";

        ChatAnswerResponse first = chatService.chat(
                request(question, null, List.of(COURSE, OTHER_COURSE), TRACE_ID + "-scope-norm-1", null));
        ChatAnswerResponse second = chatService.chat(
                request(question, null, List.of(OTHER_COURSE, COURSE, COURSE), TRACE_ID + "-scope-norm-2", null));

        assertTrue(first.fallback());
        assertTrue(second.fallback());
        assertEquals(1, embeddingModel.callCount(), "同一可访问集合的顺序/重复差异必须归一化到同一 scope");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"));
        assertNotNull(stringRedisTemplate.opsForValue().get(
                LowConfidenceCache.buildKey(null, List.of(COURSE, OTHER_COURSE), question)));
    }

    @Test
    @DisplayName("courseId 场景：同一课程同一问题，可访问范围变化不影响命中（courseId 作用域保持 T2.7 语义）")
    void courseScopedCacheIgnoresAccessibleScopeVariation() {
        insertUnrelatedChunk(COURSE, DOCUMENT_ID);
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "课程 FAQ", "课程回答", true);
        String question = "课程作用域缓存问题";

        ChatAnswerResponse first = chatService.chat(
                request(question, COURSE, ACCESSIBLE, TRACE_ID + "-course-scope-1", null));
        ChatAnswerResponse second = chatService.chat(
                request(question, COURSE, List.of(COURSE), TRACE_ID + "-course-scope-2", null));

        assertTrue(first.fallback());
        assertTrue(second.fallback());
        assertEquals(1, embeddingModel.callCount(), "courseId 作用域只按课程隔离，不受可访问范围变化影响");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"));
        assertNotNull(stringRedisTemplate.opsForValue().get(
                LowConfidenceCache.buildKey(COURSE, List.of(COURSE), question)));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void insertUnrelatedChunk(long courseId, long documentId) {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, documentId, courseId, "无关文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, courseId, 0, "无关内容",
                TestEmbeddingModel.deterministicVector("完全不相关的另一个主题"));
    }

    private ChatRequest request(String question, Long courseId, String traceId, String sessionId) {
        return request(question, courseId, List.of(COURSE, OTHER_COURSE), traceId, sessionId);
    }

    private ChatRequest request(String question, Long courseId, List<Long> accessible,
                                String traceId, String sessionId) {
        return new ChatRequest(traceId, 10001L, question, courseId, accessible, null, sessionId);
    }
}
