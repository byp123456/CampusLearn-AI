package com.campuslearn.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 公网更新 FAQ 请求 {@code PUT /api/v1/admin/ai/faq/{faqId}}（{@code Implements.md} v1.4 §9.4，OPERATOR/ADMIN）。
 *
 * <p>全量覆盖语义；{@code enabled} 缺省 true（管理端可显式传 false 下线）。
 *
 * @param question 问题（1–500）
 * @param answer   回答（1–2000）
 * @param courseId 课程 ID（可空=全局；有值时业务侧校验课程存在）
 * @param enabled  上下线开关（可空=默认 true）
 */
public record FaqUpdateRequest(
        @NotBlank(message = "question 必填")
        @Size(max = 500, message = "question 长度不能超过 500")
        String question,

        @NotBlank(message = "answer 必填")
        @Size(max = 2000, message = "answer 长度不能超过 2000")
        String answer,

        @Positive(message = "courseId 必须为正整数")
        Long courseId,

        Boolean enabled) {
}
