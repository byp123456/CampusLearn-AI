package com.campuslearn.ai.faq.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 内部更新 FAQ 请求（{@code Implements.md} v1.4 §11.8.3，全量覆盖语义）。
 *
 * <p>{@code courseId} 允许为 {@code null}（表示全局）；{@code enabled} 必填。
 *
 * @param question 问题（必填 1–500）
 * @param answer   回答（必填 1–2000）
 * @param courseId 课程 ID（必填字段，可为 null=全局）
 * @param enabled  上下线开关（必填）
 * @param traceId  全链路追踪 ID（必填，同时要求 X-Trace-Id 头）
 */
public record FaqUpdateRequest(
        @NotBlank(message = "question 必填")
        @Size(max = 500, message = "question 长度不能超过 500")
        String question,

        @NotBlank(message = "answer 必填")
        @Size(max = 2000, message = "answer 长度不能超过 2000")
        String answer,

        Long courseId,

        @NotNull(message = "enabled 必填")
        Boolean enabled,

        @NotBlank(message = "traceId 必填")
        @Size(max = 64, message = "traceId 长度不能超过 64")
        String traceId) {
}
