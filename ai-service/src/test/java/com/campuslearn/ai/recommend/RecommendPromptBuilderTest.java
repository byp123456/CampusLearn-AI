package com.campuslearn.ai.recommend;

import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 推荐重排 prompt 单测（M3 T3.6 / M3 Spec §7.3）。
 *
 * <p>锁定 system 约束：只能重排候选、禁止编造课程信息、只输出 JSON、解释不承诺学习效果；
 * user 只含候选 courseId/title/score/ruleReason；模型名/温度配置注入（禁止硬编码）。
 */
class RecommendPromptBuilderTest {

    @Test
    @DisplayName("prompt 包含候选字段 + 禁止编造/只输出 JSON 约束；模型来自配置")
    void buildsPromptWithCandidateFactsAndConstraints() {
        AiProperties aiProperties = new AiProperties();
        aiProperties.getModel().setChat("test-chat-model");
        aiProperties.getModel().setMaxTokens(800);
        RecommendProperties recommendProperties = new RecommendProperties();
        recommendProperties.setTemperature(0.1d);
        RecommendPromptBuilder builder = new RecommendPromptBuilder(aiProperties, recommendProperties);

        Prompt prompt = builder.build("HOME", List.of(
                new RecommendRerankRequest.Candidate(20001L, "Java 后端实战",
                        new BigDecimal("0.76"), "与你关注的标签「java」匹配"),
                new RecommendRerankRequest.Candidate(20002L, "MySQL 性能优化",
                        new BigDecimal("0.60"), "热门课程")));

        String system = systemText(prompt);
        assertThat(system).contains("不得新增候选")
                .contains("不得编造")
                .contains("JSON")
                .contains("ranking")
                .contains("不得承诺学习效果");

        String user = userText(prompt);
        assertThat(user).contains("HOME")
                .contains("courseId=20001").contains("Java 后端实战").contains("0.76")
                .contains("与你关注的标签")
                .contains("courseId=20002").contains("MySQL 性能优化");
        assertThat(user).contains("请按 system 规则输出 JSON");

        assertThat(prompt.getOptions()).isNotNull();
        assertThat(prompt.getOptions().getModel()).isEqualTo("test-chat-model");
        assertThat(prompt.getOptions().getTemperature()).isEqualTo(0.1d);
    }

    @Test
    @DisplayName("模型覆写配置优先；空白时复用 app.ai.model.chat")
    void modelOverrideFromConfig() {
        AiProperties aiProperties = new AiProperties();
        aiProperties.getModel().setChat("default-chat-model");
        RecommendProperties properties = new RecommendProperties();
        properties.setModel("rerank-model");

        Prompt prompt = new RecommendPromptBuilder(aiProperties, properties)
                .build("LEARNING", List.of(new RecommendRerankRequest.Candidate(
                        20001L, "Java", new BigDecimal("0.5"), "标签")));

        assertThat(prompt.getOptions().getModel()).isEqualTo("rerank-model");
        assertThat(properties.modelOrNull()).isEqualTo("rerank-model");
    }

    private static String systemText(Prompt prompt) {
        return prompt.getInstructions().get(0).getText();
    }

    private static String userText(Prompt prompt) {
        return prompt.getInstructions().get(prompt.getInstructions().size() - 1).getText();
    }
}
