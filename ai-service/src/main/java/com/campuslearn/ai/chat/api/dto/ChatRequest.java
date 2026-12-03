package com.campuslearn.ai.chat.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 内部答疑请求（{@code Implements.md} v1.4 §11.1；对应公网 §6.1 data 语义）。
 *
 * @param traceId            全链路追踪 ID（必填，≤64；响应 traceId 与之一致）
 * @param userId             提问用户 ID（&gt;0；M2 仅透传/记录，不落业务主数据）
 * @param question           问题（1–1000）
 * @param courseId           可选：限定单课程检索范围（必须属于 accessibleCourseIds，否则 1001）
 * @param accessibleCourseIds 可访问课程范围（非空；答疑只在该范围内检索，越权不出结果）
 * @param model              可选：模型覆写（缺省 {@code app.ai.model.chat}，禁止硬编码）
 * @param sessionId          可选：会话 ID 回显（P1 会话历史不实现，M2 只回显）
 */
public record ChatRequest(
        @NotBlank @Size(max = 64) String traceId,
        @NotNull @Positive Long userId,
        @NotBlank @Size(min = 1, max = 1000) String question,
        @Positive Long courseId,
        @NotEmpty List<@NotNull @Positive Long> accessibleCourseIds,
        @Size(max = 64) String model,
        @Size(max = 64) String sessionId) {
}
