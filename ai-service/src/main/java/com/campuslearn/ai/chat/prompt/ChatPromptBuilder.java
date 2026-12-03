package com.campuslearn.ai.chat.prompt;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.campuslearn.ai.chat.citation.CitationParser;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 答疑 prompt 组装（Spec §8.2）：
 * <ul>
 *   <li>system：只依据资料回答、不足说不知道并建议联系教师、禁止编造、强制引用 {@code [documentId#chunkNo]}；</li>
 *   <li>user：编号 context（含文档标题/courseId/chunkNo/引用标记/原文）+ 问题；</li>
 *   <li>options：<b>DashScope 原生 {@link DashScopeChatOptions}</b>，模型名/温度/max_tokens 全部来自配置
 *       （{@code app.ai.model.*}），禁止硬编码。</li>
 * </ul>
 *
 * <p><b>T2.14 P0 修复（maxTokens 兼容）</b>：{@code spring-ai-alibaba 1.0.0-M6.1} 的
 * {@code DashScopeChatModel#createRequest} 会对 Prompt 的运行时选项执行
 * {@code ModelOptionsUtils.copyToTarget(promptOptions, ChatOptions.class, DashScopeChatOptions.class)}
 * （内部 {@code BeanWrapper} 逐属性合并）。通用 {@code ChatOptions} 携带 {@code maxTokens} 时，目标
 * {@code DashScopeChatOptions} 的上游缺陷（Lombok Builder 只生成无参 {@code Integer setMaxTokens()}，
 * 见 M6.1 源码）使该属性不可写 → {@code NotWritablePropertyException} → 每次模型调用在进入 DashScope
 * HTTP 前即失败（M2-eval-report §11 根因）。
 *
 * <p>修复方式：直接传 {@link DashScopeChatOptions}（它本身实现 {@code ChatOptions}）。此时
 * {@code copyToTarget} 命中 {@code source.getClass().isAssignableFrom(targetType)} 短路分支，原样返回，
 * 不再做 BeanWrapper 属性合并，从而绕开上游 setter 缺陷，真实 DashScope 调用恢复。
 *
 * <p><b>已知上游限制（不阻断交付）</b>：M6.1 的 {@code DashScopeChatOptions#getMaxTokens()} 恒返回
 * {@code null}（字段有值但 getter 实现缺陷），因此 {@code max_tokens} 实际不会进入 DashScope 请求体，
 * 请求回落到服务端默认值；配置项保留以便上游修复/升级后自动生效（禁止在业务代码硬编码）。
 */
@Component
public class ChatPromptBuilder {

    /** system 约束（引用格式与 {@link CitationParser} 严格一致）。 */
    public static final String SYSTEM_PROMPT = """
            你是 CampusLearn AI 课程助教。必须严格遵守以下规则：
            1. 只依据【参考资料】中的内容回答，不得使用资料之外的事实，禁止编造。
            2. 如果资料不足或无法确认，直接说明“不知道”，并建议学生联系教师，不要猜测。
            3. 每个结论后必须紧跟引用标记，格式为 [documentId#chunkNo]，例如 [90001#0]；
               只能引用【参考资料】中列出的标记，不得虚构文档 ID 或序号。
            4. 用简体中文简洁回答，可分点说明；不要输出与问题无关的内容。
            """;

    private static final int SNIPPET_CONTEXT_MAX_CHARS = 4000;

    private final AiProperties aiProperties;

    public ChatPromptBuilder(AiProperties aiProperties) {
        this.aiProperties = aiProperties;
    }

    /**
     * 组装 Prompt（DashScope 原生 options，见类注释）。
     *
     * @param question 用户问题（原文）
     * @param chunks   检索命中的 chunk（非空；低置信路径不会到达这里）
     * @param model    模型名（请求覆写或 {@code app.ai.model.chat}）
     */
    public Prompt build(String question, List<RetrievedChunk> chunks, String model) {
        StringBuilder user = new StringBuilder(1024);
        user.append("【参考资料】\n");
        int index = 1;
        for (RetrievedChunk chunk : chunks) {
            user.append('[').append(index++).append("] 引用标记：")
                    .append(CitationParser.formatMarker(chunk.documentId(), chunk.chunkNo()))
                    .append(" 文档：《").append(chunk.title()).append("》")
                    .append(" courseId=").append(chunk.courseId())
                    .append(" chunkNo=").append(chunk.chunkNo()).append('\n')
                    .append(truncate(chunk.content())).append("\n\n");
        }
        user.append("【问题】\n").append(question);

        // 必须是 DashScope 原生 options（禁止通用 ChatOptions）：见类注释 P0 根因/修复说明
        DashScopeChatOptions options = DashScopeChatOptions.builder()
                .withModel(model)
                .withTemperature(aiProperties.getModel().getTemperature())
                .withMaxToken(aiProperties.getModel().getMaxTokens())
                .build();
        return new Prompt(List.of(new SystemMessage(SYSTEM_PROMPT), new UserMessage(user.toString())), options);
    }

    private static String truncate(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= SNIPPET_CONTEXT_MAX_CHARS
                ? content
                : content.substring(0, SNIPPET_CONTEXT_MAX_CHARS);
    }
}
