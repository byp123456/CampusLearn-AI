package com.campuslearn.course.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 课程详情 VO（Implements.md §4.2）。
 */
public record CourseDetailVO(
        long courseId,
        String title,
        String description,
        String coverUrl,
        long teacherId,
        String teacherName,
        String category,
        String major,
        List<String> tags,
        String difficulty,
        int priceCent,
        int studentCount,
        String status,
        int version,
        List<ChapterVO> chapters,
        OffsetDateTime createdAt) {
}

