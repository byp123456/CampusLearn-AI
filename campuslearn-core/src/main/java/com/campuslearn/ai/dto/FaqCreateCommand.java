package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 内部新增 FAQ 命令（{@code POST /internal/v1/faq} 请求体，{@code Implements.md} v1.4 §11.8.2）。
 *
 * <p>{@code traceId} 由客户端统一注入；{@code courseId} 为 null 时不序列化（=全局 FAQ）；
 * {@code enabled} 为 null 时服务端默认 true。
 *
 * @param question 问题（1–500）
 * @param answer   回答（1–2000）
 * @param courseId 课程 ID（可空=全局）
 * @param enabled  是否启用（可空=默认 true）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FaqCreateCommand(String question, String answer, Long courseId, Boolean enabled) {
}
