package com.campuslearn.course.vo;

/**
 * 课程章节 VO（学习单元=课时级）；freePreview 标记免费试看，videoUrl 为课时视频。
 */
public record ChapterVO(
        long chapterId,
        String title,
        int sortOrder,
        String videoUrl,
        boolean freePreview) {
}
