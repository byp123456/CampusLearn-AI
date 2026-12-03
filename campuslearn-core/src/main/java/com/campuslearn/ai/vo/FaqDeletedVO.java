package com.campuslearn.ai.vo;

/**
 * 公网删除 FAQ 响应 {@code data}（{@code Implements.md} v1.4 §9.4）。
 *
 * @param faqId   FAQ ID
 * @param deleted 固定 true
 */
public record FaqDeletedVO(long faqId, boolean deleted) {
}
