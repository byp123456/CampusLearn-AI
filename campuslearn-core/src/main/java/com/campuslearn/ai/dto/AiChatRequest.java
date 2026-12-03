package com.campuslearn.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 公网答疑请求 {@code POST /api/v1/ai/chat}（{@code Implements.md} v1.4 §6.1，P0 非流式）。
 *
 * <p>Controller 只做 Bean Validation 与路由；{@code stream=true} 属于业务规则（P1 SSE 未实现），
 * 由 {@link com.campuslearn.ai.service.AiChatServiceImpl} 映射为 1001。
 *
 * @param question  问题文本（必填，1–1000）
 * @param courseId  可选：指定检索范围；必须属于当前用户已开通课程，否则 3003
 * @param sessionId 可选：会话 ID 回显（P1 会话历史不实现，M2 只回显）
 * @param stream    是否流式；默认 false，本阶段 true → 1001（P1 未实现）
 */
public record AiChatRequest(
        @NotBlank(message = "问题不能为空")
        @Size(min = 1, max = 1000, message = "问题长度必须为 1–1000 字")
        String question,

        @Positive(message = "courseId 必须为正整数")
        Long courseId,

        @Size(max = 64, message = "sessionId 长度不能超过 64")
        String sessionId,

        Boolean stream) {

    /** 是否显式请求流式（null/true/false 安全判定）。 */
    public boolean streamRequested() {
        return Boolean.TRUE.equals(stream);
    }
}
