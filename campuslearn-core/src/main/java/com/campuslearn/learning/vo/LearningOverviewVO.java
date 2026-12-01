package com.campuslearn.learning.vo;

/**
 * 课程学习概览（P1，Implements.md §19.8）。
 */
public record LearningOverviewVO(
        long courseId,
        long learnerCount,
        long completedLearnerCount,
        int completionRatePercent,
        int averageProgressPercent,
        long last7dActiveLearnerCount) {
}
