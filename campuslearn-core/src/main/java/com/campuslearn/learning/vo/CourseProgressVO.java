package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 课程级进度 VO（进度上报响应内嵌，Implements.md §19.5）。
 */
public record CourseProgressVO(
        long courseId,
        int completedChapters,
        int totalChapters,
        int progressPercent,
        String status,
        OffsetDateTime completedAt) {
}
