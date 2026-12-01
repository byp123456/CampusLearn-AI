package com.campuslearn.learning.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 学习模块对外只读影像（M3 推荐使用；学习链路不调用推荐，只写不加依赖）。
 */
public interface LearningProfileApi {

    /**
     * 用户学习画像快照；冷启动无画像返回空对象（字段为空/0）。
     */
    LearningProfileSnapshot profileOf(long userId);

    record LearningProfileSnapshot(
            long userId,
            List<Long> recentCourseIds,
            Map<String, Integer> tagWeights,
            long totalStudySeconds,
            int completedCourseCount,
            OffsetDateTime lastStudiedAt) {
    }
}
