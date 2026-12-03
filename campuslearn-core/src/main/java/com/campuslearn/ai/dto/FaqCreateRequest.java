package com.campuslearn.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 公网新增 FAQ 请求 {@code POST /api/v1/admin/ai/faq}（{@code Implements.md} v1.4 §9.3，OPERATOR/ADMIN）。
 *
 * <p>业务侧校验后转发内部 {@code POST /internal/v1/faq}（§11.8.2）；{@code enabled} 为兼容字段
 * （契约 §9.3 请求仅列 question/answer/courseId），缺省 true。
 *
 * @param question 问题（1–500）
 * @param answer   回答（1–2000）
 * @param courseId 课程 ID（可空=全局；有值时业务侧校验课程存在）
 * @param enabled  是否启用（可选，默认 true）
 */
public record FaqCreateRequest(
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
