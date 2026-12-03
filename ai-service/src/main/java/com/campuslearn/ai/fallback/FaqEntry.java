package com.campuslearn.ai.fallback;

/**
 * FAQ 兜底条目（{@code faq_entries}；{@code courseId=null} 表示全局 FAQ）。
 *
 * <p>字段与 {@code Implements.md} §11.8.1 faqs[] 对齐（M2 T2.6 只读使用；FAQ 管理接口 T2.12）。
 *
 * @param faqId    FAQ ID
 * @param courseId 课程 ID（null=全局）
 * @param question 问题（≤500）
 * @param answer   回答（≤2000）
 */
public record FaqEntry(long faqId, Long courseId, String question, String answer) {
}
