package com.campuslearn.ai.recommend;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * 推荐重排 prompt 组装（M3 T3.6 / M3 Spec §7.3）。
 *
 * <p>约束（可机械审查的 system 文案）：
 * <ul>
 *   <li><b>只能重排候选</b>：ranking 只允许候选里出现的 courseId，禁止新增/编造课程；</li>
 *   <li><b>禁止编造信息</b>：不得编造价格/教师/学习效果/课程亮点；</li>
 *   <li><b>只输出 JSON</b>：{@code {"ranking":[courseId...],"explanation":"一句解释"}}，
 *       便于服务端严格解析并做合法性校验（非法/解析失败 → 200 兜底）；</li>
 *   <li>解释只陈述标签/热门/相似事实，不承诺学习效果。</li>
 * </ul>
 *
 * <p>与答疑一致使用 DashScope 原生 {@link DashScopeChatOptions}：绕开 spring-ai-alibaba 1.0.0-M6.1
 * 的 {@code ChatOptions → DashScopeChatOptions} 属性拷贝缺陷（见 {@code ChatPromptBuilder} 类注释）。
 */
@Component
public class RecommendPromptBuilder {

    /** system 约束（解析器与之严格对应：ranking 只能来自候选、只输出 JSON）。 */
    public static final String SYSTEM_PROMPT = """
            你是 CampusLearn AI 课程推荐助手，任务是对【候选课程】做重排并给出一句解释。必须严格遵守：
            1. 只能重排【候选课程】，不得新增候选，不得编造候选之外的课程、价格、教师、学习人数或学习效果。
            2. ranking 只能包含候选列表中出现的 courseId，每个 courseId 最多出现一次，数量不超过 5 个。
            3. 只输出一个 JSON 对象，不要输出 JSON 之外的任何文字，格式为：
               {"ranking": [courseId, ...], "explanation": "一句中文解释"}
            4. explanation 不超过 80 字，只说明排序依据（兴趣标签匹配、热门、与最近学习课程相似），
               不得承诺学习效果或编造课程信息。
            """;

    private static final int TITLE_MAX_CHARS = 64;
    private static final int RULE_REASON_MAX_CHARS = 80;

    private final AiProperties aiProperties;
    private final RecommendProperties recommendProperties;

    public RecommendPromptBuilder(AiProperties aiProperties, RecommendProperties recommendProperties) {
        this.aiProperties = aiProperties;
        this.recommendProperties = recommendProperties;
    }

    /**
     * 组装重排 Prompt。
     *
     * @param scene      推荐场景（HOME/COURSE_DETAIL/LEARNING）
     * @param candidates 规则候选（非空，≤10）
     */
    public Prompt build(String scene, List<RecommendRerankRequest.Candidate> candidates) {
        StringBuilder user = new StringBuilder(512);
        user.append("【场景】").append(scene == null ? "" : scene).append('\n');
        user.append("【候选课程】\n");
        int index = 1;
        for (RecommendRerankRequest.Candidate candidate : candidates) {
            user.append(index++).append(". courseId=").append(candidate.courseId())
                    .append(" 标题=").append(truncate(candidate.title(), TITLE_MAX_CHARS))
                    .append(" 规则分=").append(formatScore(candidate.score()))
                    .append(" 规则理由=").append(truncate(candidate.ruleReason(), RULE_REASON_MAX_CHARS))
                    .append('\n');
        }
        user.append("\n请按 system 规则输出 JSON（ranking 只能来自以上 courseId）。");

        String model = recommendProperties.modelOrNull() != null
                ? recommendProperties.modelOrNull()
                : aiProperties.getModel().getChat();
        DashScopeChatOptions options = DashScopeChatOptions.builder()
                .withModel(model)
                .withTemperature(recommendProperties.getTemperature())
                .withMaxToken(aiProperties.getModel().getMaxTokens())
                .build();
        return new Prompt(List.of(new SystemMessage(SYSTEM_PROMPT), new UserMessage(user.toString())), options);
    }

    private static String formatScore(BigDecimal score) {
        return score == null ? "0.00" : score.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String truncate(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxChars ? trimmed : trimmed.substring(0, maxChars);
    }
}
