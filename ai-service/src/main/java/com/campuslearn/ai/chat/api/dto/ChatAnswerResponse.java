package com.campuslearn.ai.chat.api.dto;

import com.campuslearn.ai.fallback.FallbackType;

import java.math.BigDecimal;
import java.util.List;

/**
 * 内部答疑响应 data（{@code Implements.md} v1.4 §11.1 = §6.1 data 结构）。
 *
 * <p>语义（M2 Spec §8.2/§8.3）：
 * <ul>
 *   <li>正常回答：{@code fallback=false, fallbackType=NONE}，{@code citations} 非空（引用强制），
 *       {@code confidence=round(top1 similarity,2)}，{@code model}/{@code latencyMs} 回显；</li>
 *   <li>低置信/模型故障兜底：{@code fallback=true}，FAQ 命中时 {@code fallbackType=FAQ} + {@code faqs[]}，
 *       否则 {@code fallbackType=NONE} + 通用文案；两种兜底 {@code citations=[]}。</li>
 *   <li>熔断降级（T2.8）：{@code circuitState=OPEN}（契约 §6.1「响应 200（熔断降级）」）；普通低置信/模型故障兜底为 null。</li>
 * </ul>
 *
 * @param answer      答案文本（兜底时为 {@link com.campuslearn.ai.fallback.FallbackTexts#NOT_FOUND}）
 * @param citations   引用来源（兜底恒为空列表）
 * @param confidence  置信度（round(top1,2)；无检索结果时为 0.00）
 * @param fallback    是否兜底
 * @param fallbackType 兜底类型（正常为 NONE）
 * @param faqs        低置信 FAQ（仅 fallbackType=FAQ 时非空）
 * @param model       实际使用的模型名（兜底未调用模型时为 null）
 * @param latencyMs   服务端计时（毫秒）
 * @param sessionId   会话 ID 回显（P1 会话历史不实现）
 * @param circuitState 可空：仅因熔断降级时为 {@code OPEN}（半开失败可能为 HALF_OPEN），其余路径 null
 */
public record ChatAnswerResponse(
        String answer,
        List<ChatCitation> citations,
        BigDecimal confidence,
        boolean fallback,
        FallbackType fallbackType,
        List<ChatFaqItem> faqs,
        String model,
        long latencyMs,
        String sessionId,
        String circuitState) {
}
