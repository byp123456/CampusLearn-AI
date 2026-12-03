package com.campuslearn.course.api;

/**
 * 课程上下架状态变更事件（course → ai 适配层单向，事务提交后消费）。
 *
 * <p>M2 T2.11：课程状态变更事务提交后需调用 ai-service {@code POST /internal/v1/rag/course-status}
 * （§11.7.2），使 RAG 检索在 T+5min SLO 内过滤下架课程。事件在课程写事务内发布，
 * ai 侧监听器以 {@code AFTER_COMMIT} 消费，失败只 warn 不阻塞主业务（AGENTS §5.1 禁止事务内远程调用）。
 *
 * @param courseId 课程 ID
 * @param onShelf  生效后的上架状态（{@code true}=上架 / {@code false}=下架）
 */
public record CourseStatusChangedEvent(long courseId, boolean onShelf) {
}
