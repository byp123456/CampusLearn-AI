package com.campuslearn.course.api;

/**
 * 课程最小管理信息（M2 T2.11 RAG/FAQ 管理鉴权用）：课程存在性 + 教师归属。
 *
 * @param courseId  课程 ID
 * @param title     课程标题
 * @param teacherId 课程所属教师 ID（0 表示无归属）
 */
public record RagCourseInfo(long courseId, String title, long teacherId) {
}
