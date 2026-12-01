package com.campuslearn.course.vo;

import java.util.List;

/**
 * 课程列表项 VO（Implements.md §4.1）：不含内部字段。
 */
public record CourseSummaryVO(
        long courseId,
        String title,
        String coverUrl,
        String teacherName,
        String category,
        String major,
        List<String> tags,
        String difficulty,
        int priceCent,
        int studentCount,
        String status) {
}
