package com.campuslearn.learning.service;

/**
 * 章节集合变化后的学习档案统计重算（MAJ-06 / D-L-19）。
 *
 * <p>由 {@link com.campuslearn.learning.listener.CourseChaptersChangedListener} 在课程章节写事务
 * 提交后调用；必须使用独立新事务（AFTER_COMMIT 阶段调用默认 REQUIRED 会加入已完成事务）。
 */
public interface LearningStatsRecalcService {

    /**
     * 按课程当前未删除章节重算全部学习档案的
     * {@code total_chapters / completed_chapters / progress_sum / progress_percent / status}。
     * 保留 COMPLETED 历史状态不降级；软删除不会把非完成档案推导为 COMPLETED。
     */
    void recalculateCourseEnrollments(long courseId);
}
