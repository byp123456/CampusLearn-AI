package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 继续学习 VO（P1，Implements.md §19.7）。
 */
public record ContinueLearningVO(
        long courseId,
        String title,
        String coverUrl,
        long chapterId,
        String chapterTitle,
        int chapterProgressPercent,
        int courseProgressPercent,
        OffsetDateTime lastStudiedAt) {
}
