package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 课程上下架同步结果（{@code POST /internal/v1/rag/course-status} 响应 {@code data}，
 * {@code Implements.md} §11.7.2）。
 *
 * @param courseId 课程 ID
 * @param onShelf  生效后的上架状态（回显）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseStatusResult(long courseId, boolean onShelf) {
}
