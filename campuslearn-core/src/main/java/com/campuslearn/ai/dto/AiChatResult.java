package com.campuslearn.ai.dto;

import com.campuslearn.common.enums.FallbackType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;

/**
 * 内部答疑响应 {@code data}（{@code Implements.md} v1.4 §11.1 = §6.1 data 结构）。
 *
 * <p>语义（M2 Spec §8.2/§8.3）：
 * <ul>
 *   <li>正常回答：{@code fallback=false, fallbackType=NONE}，{@code citations} 非空（引用强制），
 *       {@code confidence=round(top1 similarity,2)}；</li>
 *   <li>ai-service 低置信/模型故障兜底：{@code fallback=true}，{@code fallbackType=FAQ} 且 {@code faqs[]}
 *       非空，或 {@code fallbackType=NONE} + "未找到可靠内容"文案；业务侧<b>原样透传</b>；</li>
 *   <li>{@code circuitState} 为 v1.4 可选字段（ai-service 侧熔断状态，缺省 null），业务侧降级时另行填充。</li>
 * </ul>
 *
 * <p>未知字段忽略（契约只加不删）；缺省字段用 null/0 兜底，避免 ai-service 版本演进导致解析失败。
 *
 * @param answer      答案文本
 * @param citations   引用来源（兜底恒为空列表）
 * @param confidence  置信度（0–1，保留 2 位小数）
 * @param fallback    是否兜底
 * @param fallbackType 兜底类型（正常为 NONE）
 * @param faqs        低置信 FAQ（仅 fallbackType=FAQ 时非空）
 * @param circuitState ai-service 侧熔断状态（可空）
 * @param model       实际使用的模型名（兜底未调用模型时为 null）
 * @param latencyMs   服务端计时（毫秒）
 * @param sessionId   会话 ID 回显（P1 预留）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AiChatResult(
        String answer,
        List<Citation> citations,
        BigDecimal confidence,
        boolean fallback,
        FallbackType fallbackType,
        List<FaqItem> faqs,
        String circuitState,
        String model,
        long latencyMs,
        String sessionId) {

    /**
     * 引用来源（{@code Implements.md} §6.1 citations[]）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Citation(
            long documentId,
            long chunkId,
            long courseId,
            String title,
            BigDecimal similarity,
            String snippet) {
    }

    /**
     * 低置信 FAQ 兜底条目（仅 fallbackType=FAQ 时非空）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FaqItem(long faqId, String question, String answer) {
    }
}
