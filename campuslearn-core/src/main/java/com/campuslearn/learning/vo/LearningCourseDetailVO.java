package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 学习详情（Implements.md §19.4）：课程级进度 + 章节目录/逐章进度。
 */
public record LearningCourseDetailVO(
        long courseId,
        String title,
        String coverUrl,
        int totalChapters,
        int completedChapters,
        int progressPercent,
        String status,
        Long lastChapterId,
        OffsetDateTime lastStudiedAt,
        OffsetDateTime completedAt,
        List<ChapterProgressVO> chapters) {
}
