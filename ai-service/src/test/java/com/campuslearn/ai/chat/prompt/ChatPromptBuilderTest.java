package com.campuslearn.ai.chat.prompt;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.campuslearn.ai.config.AiProperties;
import com.campuslearn.ai.rag.retrieval.RetrievedChunk;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.6 prompt 组装单测（Spec §8.2）：
 * system 约束（只依据资料 / 不知道就说不知道 / 联系教师 / 强制引用格式），
 * context 带 chunk 编号与引用标记，问题原文，模型名与温度经配置注入（禁止硬编码）。
 *
 * <p>T2.14 P0 回归：Prompt 的 options 必须是 <b>DashScope 原生</b> {@link DashScopeChatOptions}
 * （禁止通用 {@code ChatOptions} 携带 maxTokens —— M6.1 的 {@code copyToTarget} BeanWrapper 合并会抛
 * {@code NotWritablePropertyException}，M2-eval-report §11 根因；修复后真实 DashScope 调用恢复）。
 */
class ChatPromptBuilderTest {

    private static final String QUESTION = "Spring Boot 自动配置是怎么实现的？";

    private final ChatPromptBuilder promptBuilder = new ChatPromptBuilder(new AiProperties());

    @Test
    @DisplayName("system 约束：只依据资料、不足说不知道并建议联系教师、必须输出 [documentId#chunkNo] 引用")
    void systemPromptContainsRagConstraints() {
        Prompt prompt = promptBuilder.build(QUESTION, chunks(), "test-chat-model");

        List<Message> instructions = prompt.getInstructions();
        assertEquals(2, instructions.size(), "prompt 应为 system + user 两条消息");
        assertEquals(MessageType.SYSTEM, instructions.get(0).getMessageType());
        String system = instructions.get(0).getText();
        assertTrue(system.contains("只依据"), "system 必须约束只依据给定资料: " + system);
        assertTrue(system.contains("不知道"), "system 必须要求资料不足时说明不知道: " + system);
        assertTrue(system.contains("联系教师"), "system 必须建议联系教师: " + system);
        assertTrue(system.contains("[documentId#chunkNo]"), "system 必须约定引用格式: " + system);
        assertTrue(system.contains("禁止编造") || system.contains("不得编造"), "system 必须禁止编造: " + system);
    }

    @Test
    @DisplayName("context：chunks 带编号、引用标记与原文；问题原文进 user 消息")
    void userPromptContainsNumberedChunksAndQuestion() {
        Prompt prompt = promptBuilder.build(QUESTION, chunks(), "test-chat-model");

        String user = prompt.getInstructions().get(1).getText();
        assertEquals(MessageType.USER, prompt.getInstructions().get(1).getMessageType());
        assertTrue(user.contains("【参考资料】"), user);
        assertTrue(user.contains("[1]"), "chunk 应编号: " + user);
        assertTrue(user.contains("[2]"), "chunk 应编号: " + user);
        assertTrue(user.contains("[90001#0]"), "必须提供引用标记 [documentId#chunkNo]: " + user);
        assertTrue(user.contains("[90002#3]"), "必须提供引用标记 [documentId#chunkNo]: " + user);
        assertTrue(user.contains("Spring Boot 文档"), user);
        assertTrue(user.contains("chunk 内容一"), "chunk 原文必须进 context: " + user);
        assertTrue(user.contains("【问题】"), user);
        assertTrue(user.contains(QUESTION), user);
    }

    @Test
    @DisplayName("T2.14 P0：options 为 DashScope 原生类型（禁止通用 ChatOptions），模型名/温度/maxTokens 来自配置")
    void chatOptionsAreDashScopeNativeAndComeFromConfiguration() {
        AiProperties properties = new AiProperties();
        properties.getModel().setTemperature(0.15d);
        properties.getModel().setMaxTokens(512);
        ChatPromptBuilder builder = new ChatPromptBuilder(properties);

        Prompt prompt = builder.build(QUESTION, chunks(), "qwen-max-configured");

        // 关键回归：真实传给 ChatModel 的 options 必须是 DashScopeChatOptions（copyToTarget 短路，避开 M6.1 合并缺陷）
        DashScopeChatOptions options = assertInstanceOf(DashScopeChatOptions.class, prompt.getOptions(),
                "Prompt options 必须是 DashScopeChatOptions，否则 DashScopeChatModel 合并 maxTokens 时抛 NotWritablePropertyException");
        assertEquals("qwen-max-configured", options.getModel());
        assertEquals(0.15d, options.getTemperature());
        // M6.1 上游缺陷：getMaxTokens() 恒 null，唯一可读取字段的入口是无参 setMaxTokens()（返回字段值）
        assertEquals(512, options.setMaxTokens(), "maxTokens 配置必须写入 DashScopeChatOptions 字段（配置化，禁止硬编码）");
    }

    @Test
    @DisplayName("默认温度 0.2（Spec §8.2）、默认 max_tokens=800 来自配置")
    void defaultTemperatureAndMaxTokensComeFromProperties() {
        AiProperties properties = new AiProperties();
        assertEquals(0.2d, properties.getModel().getTemperature());
        assertEquals(800, properties.getModel().getMaxTokens());

        Prompt prompt = new ChatPromptBuilder(properties).build(QUESTION, chunks(), "qwen-plus");
        DashScopeChatOptions options = assertInstanceOf(DashScopeChatOptions.class, prompt.getOptions());
        assertNotNull(options);
        assertEquals(0.2d, options.getTemperature());
        assertEquals(800, options.setMaxTokens());
    }

    private List<RetrievedChunk> chunks() {
        return List.of(
                new RetrievedChunk(1L, 90001L, 20001L, "Spring Boot 文档", 0, "chunk 内容一", 0.91d),
                new RetrievedChunk(2L, 90002L, 20001L, "Spring Boot 文档二", 3, "chunk 内容二", 0.83d));
    }
}
