package com.campuslearn.learning.domain;

import com.campuslearn.common.enums.LearningStatus;

/**
 * 学习进度合并领域逻辑（纯函数，可单测）：
 * 百分比只增不减、状态单向前进、完成状态服务端推导（D-L-02/D-L-03）。
 *
 * <p>MAJ-06/D-L-19：课程级统计口径统一为「当前未删除章节」——读路径与上报路径共用本类，
 * 且非终态推导**不会**产生 COMPLETED（完成只能来自本次上报的完成迁移，软删除不得误完成）。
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
     * 非终态推导（MAJ-06）：有进度/已完成章节即 IN_PROGRESS，否则 NOT_STARTED；<b>永不返回 COMPLETED</b>。
     *
     * <p>完成状态是历史事实且只能由 {@code reportProgress} 的完成迁移写入；软删除章节后
     * 即使剩余章节都已完成，也不能在统计/读路径把它一次性推导为 COMPLETED。
     */
    public static LearningStatus deriveNonTerminalStatus(int progressPercent, int completedChapters) {
        return progressPercent > 0 || completedChapters > 0
                ? LearningStatus.IN_PROGRESS : LearningStatus.NOT_STARTED;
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
