package com.campuslearn.course.api;

/**
 * 课程文档删除事件（course → ai 适配层单向，事务提交后消费）。
 *
 * <p>M2 T2.11：M1.6 预览文档删除接口（物理删除业务行）提交后需调用 ai-service
 * {@code DELETE /internal/v1/rag/documents/{documentId}}（§11.7.1）同步软删 + 删向量（T+1min SLO）。
 * 事件在课程写事务内发布，ai 侧监听器以 {@code AFTER_COMMIT} 消费，失败只 warn 不阻塞主业务。
 *
 * @param courseId   课程 ID（日志/审计用）
 * @param documentId 业务文档 ID（内部删除接口路径参数）
 */
public record CourseDocumentDeletedEvent(long courseId, long documentId) {
}
