package com.campuslearn.course.api;

import java.util.List;

/**
 * 学习模块课程视图（跨模块只读）：章节列表用于学习进度与完成推导。
 *
 * @param status 课程状态（ON_SHELF/OFF_SHELF/...）
 * @param tags   归一后的标签（画像聚合使用）
 */
public record CourseLearningInfo(
        long courseId,
        String title,
        String coverUrl,
        String status,
        int priceCent,
        long teacherId,
        List<String> tags,
        List<ChapterInfo> chapters) {

    public record ChapterInfo(long chapterId, String title, int sortOrder, String videoUrl, boolean freePreview) {
    }
}

