package com.campuslearn.ai.support;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 可替换的 Fake {@link ChatModel}（T2.6 测试要求：不调用 DashScope 外网）。
 *
 * <p>能力：
 * <ul>
 *   <li>{@link #respondWith(String)} 指定下一次/后续回答文本（可含合法引用标记）；</li>
 *   <li>{@link #failWith(RuntimeException)} 模拟 DashScope 超时/5xx/熔断（验证 200 兜底）；</li>
 *   <li>{@link #blankAnswer()} 返回空文本（验证按模型失败兜底）；</li>
 *   <li>记录调用次数与收到的 {@link Prompt}，用于断言“低置信不调用模型”、
 *       prompt 约束/chunk 编号/模型名配置化。</li>
 * </ul>
 */
public class TestChatModel implements ChatModel {

    private final AtomicInteger callCount = new AtomicInteger();
    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();
    private volatile String answer;
    private volatile RuntimeException failure;
    private volatile boolean blankAnswer;

    @Override
    public ChatResponse call(Prompt prompt) {
        callCount.incrementAndGet();
        prompts.add(prompt);
        if (failure != null) {
            throw failure;
        }
        String text = blankAnswer ? "" : (answer == null ? "默认回答（Fake ChatModel）" : answer);
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    public void respondWith(String answer) {
        this.answer = answer;
        this.failure = null;
        this.blankAnswer = false;
    }

    public void failWith(RuntimeException failure) {
        this.failure = failure;
    }

    public void blankAnswer() {
        this.blankAnswer = true;
        this.answer = null;
        this.failure = null;
    }

    public void reset() {
        this.answer = null;
        this.failure = null;
        this.blankAnswer = false;
        this.callCount.set(0);
        this.prompts.clear();
    }

    public int callCount() {
        return callCount.get();
    }

    public List<Prompt> prompts() {
        return List.copyOf(prompts);
    }

    public Prompt lastPrompt() {
        return prompts.isEmpty() ? null : prompts.get(prompts.size() - 1);
    }

    /** 最后一次 prompt 的 system 文本（第一条 SystemMessage）。 */
    public String lastSystemText() {
        Prompt prompt = lastPrompt();
        if (prompt == null) {
            return null;
        }
        return prompt.getInstructions().stream()
                .filter(message -> message.getMessageType() == org.springframework.ai.chat.messages.MessageType.SYSTEM)
                .findFirst()
                .map(Message::getText)
                .orElse(null);
    }

    /** 最后一次 prompt 的 user 文本（最后一条消息）。 */
    public String lastUserText() {
        Prompt prompt = lastPrompt();
        if (prompt == null || prompt.getInstructions().isEmpty()) {
            return null;
        }
        return prompt.getInstructions().get(prompt.getInstructions().size() - 1).getText();
    }

    /** 最后一次 prompt 的 options（模型名/温度等，验证配置化）。 */
    public ChatOptions lastOptions() {
        Prompt prompt = lastPrompt();
        return prompt == null ? null : prompt.getOptions();
    }
}
