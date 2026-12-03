package com.campuslearn.ai.vo;

/**
 * 公网 FAQ 列表项（{@code Implements.md} v1.4 §9.4：运营查询）。
 *
 * @param faqId     FAQ ID
 * @param question  问题
 * @param answer    回答
 * @param courseId  课程 ID（null=全局）
 * @param enabled   是否启用
 * @param createdAt ISO-8601 创建时间
 * @param updatedAt ISO-8601 更新时间
 */
public record FaqVO(
        long faqId,
        String question,
        String answer,
        Long courseId,
        boolean enabled,
        String createdAt,
        String updatedAt) {
}
