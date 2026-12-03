package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 内部更新 FAQ 命令（{@code PUT /internal/v1/faq/{faqId}} 请求体，{@code Implements.md} v1.4 §11.8.3）。
 *
 * <p>全量覆盖语义：{@code courseId=null} 表示全局 FAQ（服务端按 null 处理）；{@code enabled} 必填。
 * {@code traceId} 由客户端统一注入。
 *
 * @param question 问题（1–500）
 * @param answer   回答（1–2000）
 * @param courseId 课程 ID（null=全局）
 * @param enabled  上下线开关
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FaqUpdateCommand(String question, String answer, Long courseId, Boolean enabled) {
}
