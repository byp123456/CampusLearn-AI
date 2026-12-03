package com.campuslearn.ai.faq;

import java.time.LocalDateTime;

/**
 * FAQ 条目（{@code faq_entries}；{@code courseId=null} 表示全局 FAQ）。
 *
 * <p>字段与 {@code Implements.md} v1.4 §11.8.1 faqs[] 对齐（含运营维护所需的 enabled/时间字段）。
 *
 * @param faqId     FAQ ID
 * @param courseId  课程 ID（null=全局）
 * @param question  问题（≤500）
 * @param answer    回答（≤2000）
 * @param enabled   是否启用（兜底查询仅 enabled=true）
 * @param createdAt 创建时间（库内 timestamp(3)，接口按 §1.9 转 ISO-8601 带偏移）
 * @param updatedAt 更新时间
 */
public record FaqRecord(
        long faqId,
        Long courseId,
        String question,
        String answer,
        boolean enabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
