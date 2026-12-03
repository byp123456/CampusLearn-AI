package com.campuslearn.ai.faq.api.dto;

/**
 * 内部删除 FAQ 响应 {@code data}（{@code Implements.md} v1.4 §11.8.4）。
 *
 * <p>物理删除（{@code faq_entries} 无软删列）；重复删除/不存在 → 3001，但状态幂等。
 *
 * @param faqId   FAQ ID
 * @param deleted 固定 {@code true}
 */
public record FaqDeletedResponse(long faqId, boolean deleted) {
}
