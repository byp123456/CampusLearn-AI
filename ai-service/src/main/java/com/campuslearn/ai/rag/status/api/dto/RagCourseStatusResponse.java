package com.campuslearn.ai.rag.status.api.dto;

/**
 * 内部课程上下架状态同步响应 {@code data}（{@code Implements.md} v1.4 §11.7.2）。
 *
 * @param courseId 课程 ID
 * @param onShelf  生效后的上架状态（回显生效值）
 */
public record RagCourseStatusResponse(long courseId, boolean onShelf) {
}
