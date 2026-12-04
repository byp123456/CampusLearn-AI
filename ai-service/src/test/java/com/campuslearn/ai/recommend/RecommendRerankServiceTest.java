package com.campuslearn.ai.recommend;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 推荐重排服务单测（M3 T3.6）：合法输出/非法输出/空输出/模型异常兜底 + scene 校验。
 *
 * <p>contract 级（内部签名/Fake ChatModel）由 {@link RecommendRerankApiContractTest} 覆盖；
 * 本类用 Mock ChatModel 聚焦服务编排与降级语义（失败返回原候选顺序，不抛 5xx）。
 */
class RecommendRerankServiceTest {

    private static final String TRACE_ID = "trace-rerank-unit";

    private ChatModel chatModel;
    private RecommendProperties properties;
    private RecommendRerankService service;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        AiProperties aiProperties = new AiProperties();
        aiProperties.getModel().setChat("test-chat-model");
        properties = new RecommendProperties();
        service = new RecommendRerankService(
                chatModel,
                new RecommendPromptBuilder(aiProperties, properties),
                new RecommendRerankParser(new ObjectMapper()),
                new RecommendResilience(CircuitBreakerRegistry.ofDefaults()),
                properties);
    }

    @Test
    @DisplayName("合法模型输出：返回 ranking + explanation，fallback=false")
    void validOutputApplied() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response(
                "{\"ranking\":[20002,20001],\"explanation\":\"按标签匹配优先\"}"));

        RecommendRerankResponse response = service.rerank(request());

        assertThat(response.fallback()).isFalse();
        assertThat(response.ranking()).containsExactly(20002L, 20001L);
        assertThat(response.explanation()).isEqualTo("按标签匹配优先");
    }

    @Test
    @DisplayName("非法/空模型输出：原候选顺序 + explanation=null + fallback=true（不抛异常）")
    void invalidOutputFallsBack() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response("这不是 JSON"));
        RecommendRerankResponse invalid = service.rerank(request());
        assertThat(invalid.fallback()).isTrue();
        assertThat(invalid.ranking()).containsExactly(20001L, 20002L);
        assertThat(invalid.explanation()).isNull();

        when(chatModel.call(any(Prompt.class))).thenReturn(response("   "));
        RecommendRerankResponse blank = service.rerank(request());
        assertThat(blank.fallback()).isTrue();
        assertThat(blank.ranking()).containsExactly(20001L, 20002L);
    }

    @Test
    @DisplayName("模型异常：200 兜底（原顺序 + fallback=true），不向上抛 5xx")
    void modelFailureFallsBack() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("dashscope timeout"));

        RecommendRerankResponse response = service.rerank(request());

        assertThat(response.fallback()).isTrue();
        assertThat(response.ranking()).containsExactly(20001L, 20002L);
        assertThat(response.explanation()).isNull();
    }

    @Test
    @DisplayName("ranking 含候选外 courseId / 重复 → 兜底（保留规则顺序）")
    void invalidRankingFallsBack() {
        when(chatModel.call(any(Prompt.class))).thenReturn(response(
                "{\"ranking\":[99999,20001],\"explanation\":\"x\"}"));
        assertThat(service.rerank(request()).fallback()).isTrue();

        when(chatModel.call(any(Prompt.class))).thenReturn(response(
                "{\"ranking\":[20001,20001],\"explanation\":\"x\"}"));
        assertThat(service.rerank(request()).fallback()).isTrue();
    }

    @Test
    @DisplayName("scene 非法 → 1001（请求级校验失败，不进入模型调用）")
    void invalidSceneRejected() {
        RecommendRerankRequest invalidScene = new RecommendRerankRequest(
                TRACE_ID, 10001L, "UNKNOWN", request().candidates());

        assertThatThrownBy(() -> service.rerank(invalidScene))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("explanation 超长截断到配置上限")
    void explanationTruncated() {
        properties.setExplanationMaxChars(20);
        when(chatModel.call(any(Prompt.class))).thenReturn(response(
                "{\"ranking\":[20001],\"explanation\":\"" + "解".repeat(100) + "\"}"));

        RecommendRerankResponse response = service.rerank(request());

        assertThat(response.explanation()).hasSize(20);
    }

    // ------------------------------------------------------------------ helpers

    private static RecommendRerankRequest request() {
        return new RecommendRerankRequest(TRACE_ID, 10001L, "HOME", List.of(
                new RecommendRerankRequest.Candidate(20001L, "Java 后端实战",
                        new BigDecimal("0.76"), "与你关注的标签「java」匹配"),
                new RecommendRerankRequest.Candidate(20002L, "MySQL 性能优化",
                        new BigDecimal("0.60"), "热门课程")));
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
