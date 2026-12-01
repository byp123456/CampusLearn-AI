package com.campuslearn.learning.domain;

import com.campuslearn.common.enums.LearningStatus;

/**
 * 学习进度合并领域逻辑（纯函数，可单测）：
 * 百分比只增不减、状态单向前进、完成状态服务端推导（D-L-02/D-L-03）。
 */
public final class LearningProgressMerger {

    private LearningProgressMerger() {
    }

    public static int clampPercent(int percent) {
        return Math.max(0, Math.min(100, percent));
    }

    public static int mergedPercent(int persistedPercent, int reportedPercent) {
        return Math.max(clampPercent(persistedPercent), clampPercent(reportedPercent));
    }

    public static LearningStatus deriveChapterStatus(int percent) {
        if (percent >= 100) {
            return LearningStatus.COMPLETED;
        }
        return percent > 0 ? LearningStatus.IN_PROGRESS : LearningStatus.NOT_STARTED;
    }

    /**
     * 状态只前进：COMPLETED 永不回退；其余取「更靠后」的状态。
     */
    public static LearningStatus mergeStatus(LearningStatus persisted, LearningStatus derived) {
        if (persisted == LearningStatus.COMPLETED || derived == LearningStatus.COMPLETED) {
            return LearningStatus.COMPLETED;
        }
        if (persisted == LearningStatus.IN_PROGRESS || derived == LearningStatus.IN_PROGRESS) {
            return LearningStatus.IN_PROGRESS;
        }
        return LearningStatus.NOT_STARTED;
    }

    /**
     * 课程完成迁移：全部章节完成且章节数 > 0。
     */
    public static boolean isCompletionTransition(LearningStatus persisted, LearningStatus merged) {
        return persisted != LearningStatus.COMPLETED && merged == LearningStatus.COMPLETED;
    }

    public static int coursePercent(int progressSum, int totalChapters) {
        if (totalChapters <= 0) {
            return 0;
        }
        return Math.min(100, (int) Math.round(progressSum * 1.0 / totalChapters));
    }

    /**
     * 课程状态：全部章节完成 → COMPLETED；已有进度 → IN_PROGRESS；否则保持/初始 NOT_STARTED。
     */
    public static LearningStatus deriveCourseStatus(LearningStatus persisted, int completedChapters,
                                                    int totalChapters, int progressPercent) {
        if (persisted == LearningStatus.COMPLETED) {
            return LearningStatus.COMPLETED;
        }
        if (totalChapters > 0 && completedChapters >= totalChapters) {
            return LearningStatus.COMPLETED;
        }
        if (progressPercent > 0 || completedChapters > 0) {
            return LearningStatus.IN_PROGRESS;
        }
        return LearningStatus.NOT_STARTED;
    }
}
