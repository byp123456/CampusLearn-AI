package com.campuslearn.ai.chat;

import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.7 {@code low_confidence_queries} 质量数据落库集成测试（真实 PG test 库 + 真实 Redis db1 +
 * Fake Embedding/ChatModel，禁止外网/H2）。
 *
 * <p>覆盖 Spec §6.5/§8.6：低置信首次路径写入
 * {@code trace_id/user_id/course_id/query_hash(裸 64 位小写 hex sha256 原问题)/query_preview(≤200 脱敏)/
 * top_similarity(4 位小数)/fallback_type(FAQ/NONE)}；缓存命中不重复落库；
 * 模型故障（非低置信）兜底不写质量数据（避免把可用性故障污染质量数据）。
 */
class LowConfidenceQualityIntegrationTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final long DOCUMENT_ID = 970000001L;
    private static final String TRACE_ID = "trace-lowconf-quality";

    @Autowired
    private ChatService chatService;

    @Test
    @DisplayName("低置信（FAQ）落库：7 字段正确 + query_preview 脱敏 + top_similarity 4 位小数")
    void lowConfidenceQueryPersistsQualityFields() {
        insertUnrelatedChunk();
        long faqId = RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "课程 FAQ", "课程回答", true);
        String question = "我的邮箱 student@example.com，Spring Boot 配置怎么处理？";
        String traceId = TRACE_ID + "-fields";

        ChatAnswerResponse response = chatService.chat(request(question, traceId));
        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(faqId, response.faqs().get(0).faqId());

        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"));
        assertEquals(traceId, value("trace_id", String.class));
        assertEquals(10001L, value("user_id", Long.class));
        assertEquals(COURSE, value("course_id", Long.class));
        assertEquals(sha256Hex(question), value("query_hash", String.class),
                "query_hash 必须是原问题 sha256 裸 64 位小写 hex");
        String preview = value("query_preview", String.class);
        assertNotNull(preview);
        assertTrue(preview.length() <= 200, "query_preview ≤200: " + preview.length());
        assertTrue(preview.contains("[email]"), "query_preview 必须脱敏邮箱: " + preview);
        assertFalse(preview.contains("student@example.com"), "query_preview 不得包含明文邮箱: " + preview);
        BigDecimal topSimilarity = value("top_similarity", BigDecimal.class);
        assertNotNull(topSimilarity);
        assertEquals(4, topSimilarity.scale(), "top_similarity 必须保留 4 位小数: " + topSimilarity);
        assertTrue(topSimilarity.compareTo(new BigDecimal("0.5")) < 0,
                "低置信记录 top_similarity < 阈值: " + topSimilarity);
        assertEquals("FAQ", value("fallback_type", String.class));
    }

    @Test
    @DisplayName("低置信（无 FAQ → NONE）落库 fallback_type=NONE；query_preview 截断 ≤200")
    void noneFallbackTypePersistedAndPreviewTruncated() {
        insertUnrelatedChunk();
        String question = "问".repeat(400);
        String traceId = TRACE_ID + "-truncate";

        ChatAnswerResponse response = chatService.chat(request(question, traceId));
        assertTrue(response.fallback());
        assertEquals(FallbackType.NONE, response.fallbackType());

        assertEquals(traceId, value("trace_id", String.class));
        assertEquals("NONE", value("fallback_type", String.class));
        String preview = value("query_preview", String.class);
        assertNotNull(preview);
        assertEquals(200, preview.length(), "VARCHAR(200) 截断必须精确到 200 字符");
        assertEquals(sha256Hex(question), value("query_hash", String.class));
    }

    @Test
    @DisplayName("缓存命中路径不重复落库（同一低置信 query 只落一次）")
    void cacheHitDoesNotInsertDuplicateQualityRecord() {
        insertUnrelatedChunk();
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "课程 FAQ", "课程回答", true);
        String question = "重复的低置信问题";

        ChatAnswerResponse first = chatService.chat(request(question, TRACE_ID + "-dup-1"));
        ChatAnswerResponse hit = chatService.chat(request(question, TRACE_ID + "-dup-2"));

        assertTrue(first.fallback());
        assertTrue(hit.fallback());
        assertEquals(1, embeddingModel.callCount(), "第二次为缓存命中，不重复检索");
        assertEquals(1, countRows("SELECT COUNT(*) FROM low_confidence_queries"),
                "缓存命中路径不得重复落库");
    }

    @Test
    @DisplayName("模型故障（非低置信）兜底不写质量数据（可用性故障不污染低置信质量数据）")
    void modelFailureFallbackIsNotQualityRecorded() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "Spring Boot 文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "命中内容",
                TestEmbeddingModel.deterministicVector("Spring Boot 自动配置原理"));
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "模型故障 FAQ", "模型故障回答", true);
        chatModel.failWith(new IllegalStateException("simulated dashscope timeout"));

        ChatAnswerResponse response = chatService.chat(
                request("Spring Boot 自动配置原理", TRACE_ID + "-model-fail"));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(0, countRows("SELECT COUNT(*) FROM low_confidence_queries"),
                "模型故障兜底不属于低置信质量数据，不落库");
        assertNull(response.circuitState(), "首次模型故障（熔断未 Open）不带 circuitState");
    }

    @Test
    @DisplayName("依赖健康时检索失败（embedding 异常）按低置信兜底落库 top_similarity=0.0000")
    void retrievalFailureRecordedWithZeroSimilarity() {
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "检索故障 FAQ", "检索故障回答", true);
        embeddingModel.failAlways(true);
        String traceId = TRACE_ID + "-retrieval-fail";

        ChatAnswerResponse response = chatService.chat(request("检索依赖失败问题", traceId));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(traceId, value("trace_id", String.class));
        assertEquals("FAQ", value("fallback_type", String.class));
        BigDecimal topSimilarity = value("top_similarity", BigDecimal.class);
        assertNotNull(topSimilarity);
        assertEquals(0, new BigDecimal("0.0000").compareTo(topSimilarity));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void insertUnrelatedChunk() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "无关文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "无关内容",
                TestEmbeddingModel.deterministicVector("完全不相关的另一个主题"));
    }

    private ChatRequest request(String question, String traceId) {
        return new ChatRequest(traceId, 10001L, question, COURSE, List.of(COURSE), null, null);
    }

    private <T> T value(String column, Class<T> type) {
        return jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM low_confidence_queries ORDER BY id DESC LIMIT 1", type);
    }

    private static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(Character.forDigit((value >> 4) & 0x0F, 16));
                hex.append(Character.forDigit(value & 0x0F, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

}
