package com.campuslearn.ai.rag.status.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * 内部课程上下架状态同步请求（{@code Implements.md} v1.4 §11.7.2）。
 *
 * <p>业务侧在课程状态变更事务<b>提交后</b>调用；同状态重复/乱序调用以最后一次为准（LWW）。
 *
 * @param courseId 课程 ID（必填 &gt;0）
 * @param onShelf  {@code true} 上架 / {@code false} 下架（必填）
 * @param traceId  全链路追踪 ID（必填，同时要求 {@code X-Trace-Id} 头）
 */
public record RagCourseStatusRequest(
        @NotNull(message = "courseId 必填")
        @Positive(message = "courseId 必须大于 0")
        Long courseId,

        @NotNull(message = "onShelf 必填")
        Boolean onShelf,

        @NotNull(message = "traceId 必填")
        @Size(max = 64, message = "traceId 长度不能超过 64")
        String traceId) {
}
