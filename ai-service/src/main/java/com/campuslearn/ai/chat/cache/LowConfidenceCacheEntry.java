package com.campuslearn.ai.chat.cache;

import com.campuslearn.ai.chat.api.dto.ChatFaqItem;
import com.campuslearn.ai.fallback.FallbackType;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;

/**
 * 低置信兜底缓存值（T2.7；Spec §8.4「值为兜底响应 JSON」）。
 *
 * <p>只保存可复用的兜底字段：{@code fallbackType}、{@code answer}、{@code confidence}、{@code faqs[]}；
 * <b>不保存</b> userId/traceId/sessionId/query 明文（缓存跨用户共享，避免敏感信息扩散）。
 *
 * @param fallbackType 兜底类型（只应为 FAQ/NONE；缓存只写低置信兜底响应）
 * @param answer       兜底文案（{@code FallbackTexts.NOT_FOUND}）
 * @param confidence   置信度（round2(top1)）
 * @param faqs         低置信 FAQ 列表（fallbackType=NONE 时为空）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LowConfidenceCacheEntry(
        FallbackType fallbackType,
        String answer,
        BigDecimal confidence,
        List<ChatFaqItem> faqs) {
}
