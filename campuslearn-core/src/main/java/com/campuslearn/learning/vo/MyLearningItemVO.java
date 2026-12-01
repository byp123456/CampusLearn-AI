package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 我的学习列表项（Implements.md §19.3）。
 */
public record MyLearningItemVO(
        long courseId,
        String title,
        String coverUrl,
        int totalChapters,
        int completedChapters,
        int progressPercent,
        String status,
        Long lastChapterId,
        String lastChapterTitle,
        OffsetDateTime lastStudiedAt,
        OffsetDateTime enrolledAt,
        OffsetDateTime completedAt) {
}
