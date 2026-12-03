package com.campuslearn.ai.faq.api.dto;

/**
 * 内部更新 FAQ 响应 {@code data}（{@code Implements.md} v1.4 §11.8.3）。
 *
 * @param faqId     FAQ ID
 * @param updatedAt ISO-8601 更新时间
 */
public record FaqUpdatedResponse(long faqId, String updatedAt) {
}
