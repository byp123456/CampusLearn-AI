package com.campuslearn.ai.chat.api.dto;

/**
 * 低置信 FAQ 兜底条目（{@code Implements.md} §6.1 / §11.8.1 兜底模式）：
 * 仅在 {@code fallback=true, fallbackType=FAQ} 时非空。
 *
 * @param faqId   FAQ ID
 * @param question 问题
 * @param answer   回答
 */
public record ChatFaqItem(long faqId, String question, String answer) {
}
