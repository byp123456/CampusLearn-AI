package com.campuslearn.course.api;

/**
 * 课程摘要（跨模块批量视图，避免 N+1）。
 */
public record CourseBrief(long courseId, String title, String coverUrl) {
}
