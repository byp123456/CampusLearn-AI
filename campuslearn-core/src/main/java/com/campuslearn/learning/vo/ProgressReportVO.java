package com.campuslearn.learning.vo;

/**
 * 进度上报响应（Implements.md §19.5）。
 */
public record ProgressReportVO(ChapterProgressVO chapter, CourseProgressVO course) {
}
