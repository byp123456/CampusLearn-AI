package com.campuslearn.ai.faq.api.dto;

/**
 * 内部新增 FAQ 响应 {@code data}（{@code Implements.md} v1.4 §11.8.2；内部成功统一 200，对外 §9.3 为 201）。
 *
 * @param faqId     新增 FAQ ID
 * @param enabled   生效启用状态
 * @param updatedAt ISO-8601 更新时间
 */
public record FaqCreatedResponse(long faqId, boolean enabled, String updatedAt) {
}
