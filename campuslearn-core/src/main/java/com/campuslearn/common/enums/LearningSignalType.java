package com.campuslearn.common.enums;

/**
 * 画像 outbox 信号类型（Implements.md §19.9）。
 */
public enum LearningSignalType {
    ENROLL(1),
    CHAPTER_START(2),
    CHAPTER_PROGRESS(1),
    CHAPTER_COMPLETE(3),
    COURSE_COMPLETE(5);

    private final int defaultWeight;

    LearningSignalType(int defaultWeight) {
        this.defaultWeight = defaultWeight;
    }

    public int defaultWeight() {
        return defaultWeight;
    }
}
