package com.campuslearn.course.api;

/**
 * 课程统计写接口（学习模块开通学习时调用，保持模块边界）。
 */
public interface CourseStatsApi {

    /**
     * 学习人数 +1（仅在新学习档案创建成功后调用）。
     */
    void incrementStudentCount(long courseId);
}
