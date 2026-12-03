package com.campuslearn.ai.chat;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatCitation;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.6 答疑编排集成测试（真实 PG test 库 + Fake EmbeddingModel + Fake ChatModel；禁止外网/H2）：
 * 检索 → prompt → 模型 → 引用校验 → confidence/fallback 全链路，含低置信不调模型、无引用兜底、
 * 多课程/越权过滤、模型异常 200 兜底、FAQ 课程优先、引用顺序去重、模型名配置化。
 */
class ChatOrchestrationIntegrationTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final long OTHER_COURSE = 20002L;
    private static final long DOCUMENT_ID = 940000001L;
    private static final long OTHER_DOCUMENT_ID = 940000002L;
    private static final String QUESTION = "Spring Boot 自动配置是怎么实现的";
    private static final List<Long> ACCESSIBLE = List.of(COURSE, OTHER_COURSE);
    private static final String TRACE_ID = "trace-chat-integration";

    @Autowired
    private ChatService chatService;
    @Autowired
    private AiProperties aiProperties;

    @Test
    @DisplayName("正常路径：检索命中 → prompt → 带合法引用答案 → citations/confidence/fallback=false")
    void normalPathReturnsCitedAnswer() {
        long ragDocumentId = insertDocumentWithChunk(DOCUMENT_ID, COURSE, "Spring Boot 文档");
        long chunkId = chunkId(ragDocumentId, 0);
        chatModel.respondWith("自动配置通过条件注解生效 " + marker(DOCUMENT_ID, 0) + "。");

        ChatAnswerResponse response = chatService.chat(
                request(QUESTION, COURSE, ACCESSIBLE, null, "session-1"));

        assertFalse(response.fallback());
        assertEquals(FallbackType.NONE, response.fallbackType());
        assertTrue(response.faqs().isEmpty());
        assertEquals(1, response.citations().size());
        ChatCitation citation = response.citations().get(0);
        assertEquals(DOCUMENT_ID, citation.documentId());
        assertEquals(chunkId, citation.chunkId());
        assertEquals(COURSE, citation.courseId());
        assertEquals("Spring Boot 文档", citation.title());
        assertEquals(4, citation.similarity().scale());
        assertEquals(0, new BigDecimal("1.0000").compareTo(citation.similarity()));
        assertTrue(citation.snippet().contains("Spring Boot 文档 命中内容"));
        assertEquals(0, new BigDecimal("1.00").compareTo(response.confidence()));
        assertEquals(2, response.confidence().scale());
        assertEquals("test-chat-model", response.model());
        assertEquals("session-1", response.sessionId());
        assertNull(response.circuitState(), "正常路径不得填 circuitState（T2.8）");
        assertTrue(response.latencyMs() >= 0);

        // 检索一次 embedding、调用一次模型；prompt 含 system 约束 / chunk 编号 / 问题
        assertEquals(1, embeddingModel.callCount());
        assertEquals(1, chatModel.callCount());
        String system = chatModel.lastSystemText();
        assertTrue(system.contains("只依据") && system.contains("不知道") && system.contains("[documentId#chunkNo]"));
        String user = chatModel.lastUserText();
        assertTrue(user.contains(QUESTION));
        assertTrue(user.contains(marker(DOCUMENT_ID, 0)));
        assertEquals("test-chat-model", chatModel.lastOptions().getModel());
        assertEquals(aiProperties.getModel().getTemperature(), chatModel.lastOptions().getTemperature());
        // T2.14 P0：真实交给 ChatModel 的 options 必须是 DashScope 原生类型（否则 M6.1 copyToTarget 合并 maxTokens 失败）
        assertInstanceOf(DashScopeChatOptions.class, chatModel.lastOptions(),
                "Prompt options 必须是 DashScopeChatOptions");
    }

    @Test
    @DisplayName("T2.14 咨询意图：N 集咨询类问题在检索/模型前兜底（不调 embedding/ChatModel，citations=[]）")
    void consultationQuestionFallsBackWithoutRetrievalOrModel() {
        // 即使知识库存在可检索内容，咨询/服务意图问题也不得进入 RAG/模型（禁止无依据课程承诺）
        insertDocumentWithChunk(DOCUMENT_ID, COURSE, "Spring Boot 文档");
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "课程更新与购买", "课程按学期更新，购买后更新内容可免费看", true);
        chatModel.respondWith("这是编造的课程承诺 " + marker(DOCUMENT_ID, 0) + "。");
        String consultationQuestion = "课程会不会持续更新，购买之后后续更新内容免费看吗？";

        ChatAnswerResponse response = chatService.chat(
                request(consultationQuestion, COURSE, ACCESSIBLE, null, null));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertTrue(response.citations().isEmpty(), "咨询兜底禁止返回引用");
        assertTrue(response.answer().contains("未找到可靠内容，建议联系教师"));
        assertEquals(1, response.faqs().size());
        assertEquals(0, chatModel.callCount(), "咨询意图不得调用模型强答");
        assertEquals(0, embeddingModel.callCount(), "咨询意图不得触发检索 embedding");
    }

    @Test
    @DisplayName("答案无引用 → 兜底（有 FAQ 用 FAQ），citations=[]，不返回模型原文")
    void answerWithoutCitationFallsBack() {
        insertDocumentWithChunk(DOCUMENT_ID, COURSE, "Spring Boot 文档");
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "自动配置常见问题", "请参考课程文档", true);
        chatModel.respondWith("自动配置就是框架帮你配置好了。");

        ChatAnswerResponse response = chatService.chat(request(QUESTION, COURSE, ACCESSIBLE, null, null));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertTrue(response.citations().isEmpty());
        assertNotEquals("自动配置就是框架帮你配置好了。", response.answer());
        assertTrue(response.answer().contains("未找到可靠内容，建议联系教师"));
        assertEquals(1, response.faqs().size());
        assertEquals("自动配置常见问题", response.faqs().get(0).question());
    }

    @Test
    @DisplayName("低置信（top1 < 阈值）→ 不调用模型，FAQ 命中返回 faqs；无 FAQ → NONE + 通用文案")
    void lowConfidenceFallsBackWithoutCallingModel() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "无关文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "无关内容",
                TestEmbeddingModel.deterministicVector("完全不相关的另一个主题"));
        long faqId = RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "课程常见问题", "课程常见回答", true);

        ChatAnswerResponse withFaq = chatService.chat(request("无人机配送路径规划", COURSE, ACCESSIBLE, null, null));

        assertTrue(withFaq.fallback());
        assertEquals(FallbackType.FAQ, withFaq.fallbackType());
        assertTrue(withFaq.citations().isEmpty());
        assertEquals(1, withFaq.faqs().size());
        assertEquals(faqId, withFaq.faqs().get(0).faqId());
        assertTrue(withFaq.confidence().compareTo(new BigDecimal("0.5")) < 0,
                "低置信 confidence 应低于阈值，实际=" + withFaq.confidence());
        assertEquals(0, chatModel.callCount(), "低置信不得调用模型（AI-03）");
        assertEquals(1, embeddingModel.callCount(), "仍应执行一次检索 embedding");

        jdbcTemplate.update("DELETE FROM faq_entries");
        // T2.7：同一低置信 query 默认命中 Redis 缓存；模拟缓存过期后验证 FAQ 删除后的 NONE 兜底
        evictLowConfidenceCache();
        ChatAnswerResponse withoutFaq = chatService.chat(request("无人机配送路径规划", COURSE, ACCESSIBLE, null, null));
        assertTrue(withoutFaq.fallback());
        assertEquals(FallbackType.NONE, withoutFaq.fallbackType());
        assertTrue(withoutFaq.faqs().isEmpty());
        assertTrue(withoutFaq.answer().contains("未找到可靠内容，建议联系教师"));
        assertEquals(0, chatModel.callCount());
    }

    @Test
    @DisplayName("FAQ 兜底课程级优先：课程级 FAQ 在全局 FAQ 之前")
    void fallbackFaqPrefersCourseLevel() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "无关文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "无关内容",
                TestEmbeddingModel.deterministicVector("另一个主题内容"));
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局 FAQ 问题", "全局 FAQ 回答", true);
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "课程 FAQ 问题", "课程 FAQ 回答", true);

        ChatAnswerResponse response = chatService.chat(request("毫不相关的问题", COURSE, ACCESSIBLE, null, null));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(2, response.faqs().size());
        assertEquals("课程 FAQ 问题", response.faqs().get(0).question(), "课程级 FAQ 必须优先");
        assertEquals("全局 FAQ 问题", response.faqs().get(1).question());
    }

    @Test
    @DisplayName("多课程可访问范围：命中第二门课程；可访问集合外的课程 chunk 不返回")
    void multiCourseAccessScopeEnforced() {
        insertDocumentWithChunk(OTHER_DOCUMENT_ID, OTHER_COURSE, "Spring Boot 文档（其它课程）");
        chatModel.respondWith("答案 " + marker(OTHER_DOCUMENT_ID, 0) + "。");

        ChatAnswerResponse multi = chatService.chat(request(QUESTION, null, ACCESSIBLE, null, null));
        assertFalse(multi.fallback());
        assertEquals(1, multi.citations().size());
        assertEquals(OTHER_COURSE, multi.citations().get(0).courseId());

        // 越权：只允许 COURSE，OTHER_COURSE 的 chunk 不得返回 → 检索为空 → 兜底
        jdbcTemplate.update("DELETE FROM faq_entries");
        chatModel.reset();
        ChatAnswerResponse restricted = chatService.chat(
                request(QUESTION, null, List.of(COURSE), null, null));
        assertTrue(restricted.fallback());
        assertTrue(restricted.citations().isEmpty());
        assertEquals(0, chatModel.callCount());
    }

    @Test
    @DisplayName("courseId 不在 accessibleCourseIds → 1001（不检索/不调用模型）")
    void courseIdOutsideAccessibleScopeRejected() {
        BizException exception = assertThrows(BizException.class, () -> chatService.chat(
                request(QUESTION, OTHER_COURSE, List.of(COURSE), null, null)));

        assertEquals(ErrorCode.PARAM_INVALID.code(), exception.errorCode().code());
        assertEquals(0, embeddingModel.callCount());
        assertEquals(0, chatModel.callCount());
    }

    @Test
    @DisplayName("ChatModel 抛异常（超时/熔断）→ 200 兜底 FAQ，不向前抛 7002/7003")
    void modelExceptionFallsBackWith200() {
        insertDocumentWithChunk(DOCUMENT_ID, COURSE, "Spring Boot 文档");
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "超时兜底问题", "超时兜底回答", true);
        chatModel.failWith(new IllegalStateException("simulated dashscope timeout"));

        ChatAnswerResponse response = assertDoesNotThrow(() -> chatService.chat(
                request(QUESTION, COURSE, ACCESSIBLE, null, null)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertTrue(response.citations().isEmpty());
        assertEquals(1, response.faqs().size());
        assertNull(response.circuitState(), "普通模型故障（熔断未 OPEN）circuitState 为 null");
    }

    @Test
    @DisplayName("检索依赖失败（embedding 异常）→ 200 兜底，不抛 7003")
    void retrievalFailureFallsBack() {
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "检索兜底问题", "检索兜底回答", true);
        embeddingModel.failAlways(true);

        ChatAnswerResponse response = assertDoesNotThrow(() -> chatService.chat(
                request(QUESTION, COURSE, ACCESSIBLE, null, null)));

        assertTrue(response.fallback());
        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(0, chatModel.callCount());
    }

    @Test
    @DisplayName("模型空答案 → 兜底 NONE（视为引用校验失败）")
    void blankModelAnswerFallsBack() {
        insertDocumentWithChunk(DOCUMENT_ID, COURSE, "Spring Boot 文档");
        chatModel.blankAnswer();

        ChatAnswerResponse response = chatService.chat(request(QUESTION, COURSE, ACCESSIBLE, null, null));

        assertTrue(response.fallback());
        assertEquals(FallbackType.NONE, response.fallbackType());
        assertTrue(response.citations().isEmpty());
    }

    @Test
    @DisplayName("citations 按 answer 出现顺序去重；重复引用只返回一次")
    void citationsFollowAnswerOrderAndDeduplicate() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "两个 chunk 的文档", "ACTIVE");
        float[] exact = TestEmbeddingModel.deterministicVector(QUESTION);
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "第一个 chunk", exact);
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 1, "第二个 chunk", exact);
        chatModel.respondWith("先 " + marker(DOCUMENT_ID, 1) + " 再 " + marker(DOCUMENT_ID, 0)
                + " 重复 " + marker(DOCUMENT_ID, 1) + "。");

        ChatAnswerResponse response = chatService.chat(request(QUESTION, COURSE, ACCESSIBLE, null, null));

        assertFalse(response.fallback());
        assertEquals(2, response.citations().size());
        assertEquals(List.of(1, 0), response.citations().stream()
                .map(citation -> chunkNoOf(citation.chunkId())).toList());
    }

    @Test
    @DisplayName("request.model 覆写配置模型并回显；sessionId 缺省为 null")
    void requestModelOverrideAndSessionEcho() {
        insertDocumentWithChunk(DOCUMENT_ID, COURSE, "Spring Boot 文档");
        chatModel.respondWith("答案 " + marker(DOCUMENT_ID, 0) + "。");

        ChatAnswerResponse response = chatService.chat(
                request(QUESTION, COURSE, ACCESSIBLE, "qwen-max-test", null));

        assertEquals("qwen-max-test", response.model());
        assertEquals("qwen-max-test", chatModel.lastOptions().getModel());
        assertNull(response.sessionId());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private long insertDocumentWithChunk(long documentId, long courseId, String title) {
        long ragDocumentId = RagDataFixtures.insertDocument(jdbcTemplate, documentId, courseId, title, "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, courseId, 0, title + " 命中内容",
                TestEmbeddingModel.deterministicVector(QUESTION));
        return ragDocumentId;
    }

    private long chunkId(long ragDocumentId, int chunkNo) {
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM rag_chunks WHERE rag_document_id = ? AND chunk_no = ?",
                Long.class, ragDocumentId, chunkNo);
        return id == null ? -1 : id;
    }

    private int chunkNoOf(long chunkId) {
        Integer chunkNo = jdbcTemplate.queryForObject(
                "SELECT chunk_no FROM rag_chunks WHERE id = ?", Integer.class, chunkId);
        return chunkNo == null ? -1 : chunkNo;
    }

    private String marker(long documentId, int chunkNo) {
        return "[" + documentId + "#" + chunkNo + "]";
    }

    private ChatRequest request(String question, Long courseId, List<Long> accessibleCourseIds,
                                String model, String sessionId) {
        return new ChatRequest(TRACE_ID, 10001L, question, courseId, accessibleCourseIds, model, sessionId);
    }
}
