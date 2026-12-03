package com.campuslearn.ai.chat;

import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.chat.cache.LowConfidenceCache;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.7 低置信缓存开关测试：{@code app.ai.lowconf-cache-enabled=false} 时
 * 读写均跳过 Redis，不缓存、不去重（每次低置信都重新检索并落库）。
 */
@TestPropertySource(properties = "app.ai.lowconf-cache-enabled=false")
class LowConfidenceCacheDisabledIntegrationTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final long DOCUMENT_ID = 980000001L;
    private static final String TRACE_ID = "trace-lowconf-disabled";

    @Autowired
    private ChatService chatService;

    @Test
    @DisplayName("开关关闭：低置信不写缓存、不命中缓存（重复 query 仍重新检索/落库）")
    void disabledCacheSkipsRedisEntirely() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "无关文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "无关内容",
                TestEmbeddingModel.deterministicVector("完全不相关的另一个主题"));
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "开关 FAQ", "开关回答", true);
        String question = "缓存开关关闭问题";

        ChatAnswerResponse first = chatService.chat(request(question, TRACE_ID + "-1"));
        ChatAnswerResponse second = chatService.chat(request(question, TRACE_ID + "-2"));

        assertTrue(first.fallback());
        assertTrue(second.fallback());
        assertEquals(FallbackType.FAQ, first.fallbackType());
        assertEquals(FallbackType.FAQ, second.fallbackType());
        assertEquals(2, embeddingModel.callCount(), "缓存关闭时两次都重新检索");
        assertEquals(2, countRows("SELECT COUNT(*) FROM low_confidence_queries"), "缓存关闭时两次都落库");
        assertNull(stringRedisTemplate.opsForValue().get(
                        LowConfidenceCache.buildKey(COURSE, List.of(COURSE), question)),
                "缓存关闭时不得写入 Redis");
        assertNull(first.circuitState());
        assertNull(second.circuitState());
    }

    private ChatRequest request(String question, String traceId) {
        return new ChatRequest(traceId, 10001L, question, COURSE, List.of(COURSE), null, null);
    }
}
