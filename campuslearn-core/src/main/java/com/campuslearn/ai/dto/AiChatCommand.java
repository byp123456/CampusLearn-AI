package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 内部答疑命令（{@code POST /internal/v1/chat} 请求体，{@code Implements.md} v1.4 §11.1）。
 *
 * <p>字段与契约一一对应：{@code traceId} 由 {@link com.campuslearn.ai.client.InternalAiClientImpl}
 * 统一从 {@code TraceContext} 注入（与其它内部 POST 一致），因此本命令不重复声明；
 * 可选字段为 null 时不序列化（服务端取默认值）。
 *
 * @param userId              提问用户 ID（必填，&gt;0）
 * @param question            问题文本（1–1000；业务侧已 trim 且非空）
 * @param courseId            可选：限定单课程检索范围（必须属于 {@code accessibleCourseIds}）
 * @param accessibleCourseIds 可访问课程范围（非空；答疑只在该范围内检索，越权不出结果）
 * @param model               可选：模型覆写（缺省由 ai-service {@code app.ai.model.chat} 决定，禁止硬编码）
 * @param sessionId           可选：会话 ID 回显（P1 会话历史不实现，M2 只回显）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AiChatCommand(
        long userId,
        String question,
        Long courseId,
        List<Long> accessibleCourseIds,
        String model,
        String sessionId) {
}
