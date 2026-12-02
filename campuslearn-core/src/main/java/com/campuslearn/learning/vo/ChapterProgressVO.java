package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 章节进度 VO（Implements.md §19.4）。
 */
public record ChapterProgressVO(
        long chapterId,
        String title,
        int sortOrder,
        int progressPercent,
        String status,
        int lastPositionSec,
        OffsetDateTime lastStudiedAt,
        OffsetDateTime completedAt,
        String videoUrl,
        boolean freePreview) {
}

