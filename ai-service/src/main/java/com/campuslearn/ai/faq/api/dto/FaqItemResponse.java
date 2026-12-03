package com.campuslearn.ai.faq.api.dto;

/**
 * 单条 FAQ 响应（{@code Implements.md} v1.4 §11.8.1 faqs[]，字段逐一对齐）。
 *
 * @param faqId     FAQ ID
 * @param question  问题（≤500）
 * @param answer    回答（≤2000）
 * @param courseId  课程 ID（null=全局）
 * @param enabled   是否启用
 * @param createdAt ISO-8601 创建时间
 * @param updatedAt ISO-8601 更新时间
 */
public record FaqItemResponse(
        long faqId,
        String question,
        String answer,
        Long courseId,
        boolean enabled,
        String createdAt,
        String updatedAt) {
}
