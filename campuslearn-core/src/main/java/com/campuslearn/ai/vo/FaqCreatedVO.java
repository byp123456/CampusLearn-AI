package com.campuslearn.ai.vo;

/**
 * 公网新增 FAQ 响应 {@code data}（{@code Implements.md} v1.4 §9.3，HTTP 201）。
 *
 * @param faqId 新增 FAQ ID
 */
public record FaqCreatedVO(long faqId) {
}
