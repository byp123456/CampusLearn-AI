package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 学习记录 VO（Implements.md §19.6）。
 */
public record LearningRecordVO(
        long recordId,
        long chapterId,
        String chapterTitle,
        String recordType,
        int progressPercent,
        int durationSec,
        OffsetDateTime clientTs,
        OffsetDateTime createdAt) {
}
