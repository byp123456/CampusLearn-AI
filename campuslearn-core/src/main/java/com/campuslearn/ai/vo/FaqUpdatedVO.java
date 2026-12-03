package com.campuslearn.ai.vo;

/**
 * 公网更新 FAQ 响应 {@code data}（{@code Implements.md} v1.4 §9.4）。
 *
 * @param faqId     FAQ ID
 * @param updatedAt ISO-8601 更新时间
 */
public record FaqUpdatedVO(long faqId, String updatedAt) {
}
