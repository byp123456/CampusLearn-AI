package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 课程上下架状态同步请求（{@code POST /internal/v1/rag/course-status}，
 * {@code Implements.md} §11.7.2）。业务侧必须在课程状态变更<b>事务提交后</b>调用。
 *
 * @param courseId 课程 ID（&gt;0）
 * @param onShelf  true 上架 / false 下架
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CourseStatusCommand(long courseId, boolean onShelf) {
}
