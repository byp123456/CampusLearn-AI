package com.campuslearn.ai.quality;

import com.campuslearn.ai.chat.AiChatMetrics;
import com.campuslearn.ai.chat.ChatService;
import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.ChatTestBase;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3 T3.7 答疑指标打点集成测试（{@code Implements.md} v1.5.1 §11.9.2 数据源）：
 * 真实 PG test 库 + Redis + Fake ChatModel/EmbeddingModel（禁止外网/H2；RED-05），验证
 * <ul>
 *   <li>{@code ai_chat_total}：进入 {@code ChatService.chat} 即 +1（含参数校验失败，口径见文档）；</li>
 *   <li>{@code ai_chat_dashscope_failure_total}：仅 ChatModel 调用失败时 +1，正常回答/低置信不增加。</li>
 * </ul>
 */
class QualityChatServiceMetricsTest extends ChatTestBase {

    private static final long COURSE = 20001L;
    private static final long DOCUMENT_ID = 991000001L;
    private static final String QUESTION = "Spring Boot 自动配置原理";

    @Autowired
    private ChatService chatService;
    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @DisplayName("ai_chat_total：每次进入 chat 计数（含参数校验失败；自启动累计口径）")
    void chatTotalCountsEveryEntryIncludingInvalidRequest() {
        long before = counterValue(AiChatMetrics.CHAT_TOTAL_COUNTER);

        ChatAnswerResponse response = chatService.chat(request("ok"));
        assertTrue(response.fallback(), "无知识库上下文时低置信兜底，但它同样计入 chatTotal");
        assertThrows(BizException.class, () -> chatService.chat(new ChatRequest(
                "", 10001L, QUESTION, COURSE, List.of(COURSE), null, null)));

        assertEquals(before + 2, counterValue(AiChatMetrics.CHAT_TOTAL_COUNTER),
                "chatTotal 口径为「进入 chat 的次数」（含参数校验失败）");
    }

    @Test
    @DisplayName("ai_chat_dashscope_failure_total：仅 ChatModel 失败时 +1；正常回答/低置信兜底不增加")
    void dashscopeFailureCountsModelFailuresOnly() {
        insertAnswerableContext();
        long before = counterValue(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER);

        chatModel.respondWith("自动配置通过条件注解生效 [" + DOCUMENT_ID + "#0]。");
        ChatAnswerResponse normal = chatService.chat(request("normal"));
        assertFalse(normal.fallback(), "模型正常返回且引用合法 → 非兜底");
        assertEquals(before, counterValue(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER),
                "正常回答不得增加 dashscopeFailureCount");

        chatModel.failWith(new IllegalStateException("simulated dashscope timeout"));
        ChatAnswerResponse failed = chatService.chat(request("failure"));
        assertTrue(failed.fallback(), "模型异常 → 200 兜底");
        assertEquals(FallbackType.FAQ, failed.fallbackType());
        assertEquals(before + 1, counterValue(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER),
                "ChatModel 调用失败必须增加 dashscopeFailureCount");

        // 低置信路径不调模型（AC-M2-03），因此不增加 dashscopeFailureCount
        chatModel.respondWith("自动配置通过条件注解生效 [" + DOCUMENT_ID + "#0]。");
        ChatAnswerResponse lowConfidence = chatService.chat(new ChatRequest(
                "trace-quality-lowconf", 10001L, "完全无关的低置信主题", COURSE,
                List.of(COURSE), null, null));
        assertTrue(lowConfidence.fallback());
        assertEquals(before + 1, counterValue(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER),
                "低置信：不调用模型 → 不计入 dashscopeFailureCount");
    }

    // ------------------------------------------------------------------ helpers

    private void insertAnswerableContext() {
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, DOCUMENT_ID, COURSE, "Spring Boot 质量台测试文档", "ACTIVE");
        RagDataFixtures.insertChunk(jdbcTemplate, ragDocumentId, COURSE, 0, "自动配置命中内容",
                TestEmbeddingModel.deterministicVector(QUESTION));
        RagDataFixtures.insertFaq(jdbcTemplate, COURSE, "质量台兜底 FAQ", "质量台兜底回答", true);
    }

    private ChatRequest request(String suffix) {
        return new ChatRequest("trace-quality-metrics-" + suffix, 10001L, QUESTION, COURSE,
                List.of(COURSE), null, null);
    }

    private long counterValue(String meterName) {
        Counter counter = meterRegistry.find(meterName).counter();
        return counter == null ? 0L : (long) counter.count();
    }
}
