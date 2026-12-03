package com.campuslearn.ai.chat;

import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.faq.FaqManagementService;
import com.campuslearn.ai.faq.api.dto.FaqCreateRequest;
import com.campuslearn.ai.faq.api.dto.FaqCreatedResponse;
import com.campuslearn.ai.faq.api.dto.FaqUpdateRequest;
import com.campuslearn.ai.support.ChatTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.12 FAQ 变更即时生效集成测试（真实 PG test 库 + 真实 Redis 低置信缓存 + Fake embedding/chat）：
 * 运营新增 FAQ 后，低置信答疑立即返回 {@code fallbackType=FAQ} 且 {@code faqs[]} 命中；
 * 禁用/删除后（缓存清理后）不再返回，回落为 {@code NONE}。
 *
 * <p>验证「FAQ 数据存 ai-service PG，低置信兜底读取同一数据源，变更无需重启」（Implements.md §9.3/§11.8）。
 */
class FaqManagementFallbackIntegrationTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final List<Long> ACCESSIBLE = List.of(COURSE);

    @Autowired
    private ChatService chatService;
    @Autowired
    private FaqManagementService faqManagementService;

    @Test
    @DisplayName("新增 FAQ → 低置信返回 FAQ 兜底命中；禁用后 NONE；重新启用恢复；删除后 NONE")
    void faqLifecycleDrivesLowConfidenceFallback() {
        FaqCreatedResponse created = faqManagementService.create(new FaqCreateRequest(
                "如何联系授课教师", "在课程页点击“咨询教师”即可", COURSE, null, "trace-faq-chat-create"));

        ChatAnswerResponse enabled = chatService.chat(chatRequest("完全没有相关资料的提问一"));
        assertTrue(enabled.fallback(), "无检索内容应走低置信兜底");
        assertEquals(FallbackType.FAQ, enabled.fallbackType());
        assertEquals(1, enabled.faqs().size());
        assertEquals(created.faqId(), enabled.faqs().get(0).faqId());
        assertEquals("如何联系授课教师", enabled.faqs().get(0).question());
        assertEquals("在课程页点击“咨询教师”即可", enabled.faqs().get(0).answer());

        // 运营禁用 → 兜底不再使用（清 Redis 低置信缓存模拟 TTL 到期后的下一次请求）
        faqManagementService.update(created.faqId(), new FaqUpdateRequest(
                "如何联系授课教师", "在课程页点击“咨询教师”即可", COURSE, false, "trace-faq-chat-disable"));
        evictLowConfidenceCache();
        ChatAnswerResponse disabled = chatService.chat(chatRequest("完全没有相关资料的提问二"));
        assertEquals(FallbackType.NONE, disabled.fallbackType(), "禁用 FAQ 不得参与兜底");
        assertTrue(disabled.faqs().isEmpty());

        // 重新启用 → 恢复命中
        faqManagementService.update(created.faqId(), new FaqUpdateRequest(
                "如何联系授课教师", "在课程页点击“咨询教师”即可", COURSE, true, "trace-faq-chat-enable"));
        evictLowConfidenceCache();
        ChatAnswerResponse reEnabled = chatService.chat(chatRequest("完全没有相关资料的提问三"));
        assertEquals(FallbackType.FAQ, reEnabled.fallbackType());
        assertEquals(1, reEnabled.faqs().size());

        // 删除 → 不再返回
        faqManagementService.delete(created.faqId());
        evictLowConfidenceCache();
        ChatAnswerResponse deleted = chatService.chat(chatRequest("完全没有相关资料的提问四"));
        assertEquals(FallbackType.NONE, deleted.fallbackType(), "删除 FAQ 后不得再参与兜底");
        assertTrue(deleted.faqs().isEmpty());
    }

    @Test
    @DisplayName("课程级 FAQ 优先于全局 FAQ（兜底读取新写入数据）")
    void courseFaqPreferredOverGlobal() {
        faqManagementService.create(new FaqCreateRequest(
                "全局问题", "全局回答", null, true, "trace-faq-chat-global"));
        faqManagementService.create(new FaqCreateRequest(
                "课程问题", "课程回答", COURSE, true, "trace-faq-chat-course"));

        ChatAnswerResponse response = chatService.chat(chatRequest("没有任何相关资料的提问"));

        assertEquals(FallbackType.FAQ, response.fallbackType());
        assertEquals(2, response.faqs().size());
        assertEquals("课程问题", response.faqs().get(0).question());
        assertEquals("全局问题", response.faqs().get(1).question());
    }

    // ------------------------------------------------------------------ helpers

    private ChatRequest chatRequest(String question) {
        return new ChatRequest("trace-faq-chat", 10001L, question, COURSE, ACCESSIBLE, null, null);
    }
}
