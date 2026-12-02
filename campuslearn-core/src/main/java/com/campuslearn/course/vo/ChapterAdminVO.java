package com.campuslearn.course.vo;

import java.time.OffsetDateTime;

/**
 * 教师端章节管理 VO（含软删除标记与试看配置）。
 */
public record ChapterAdminVO(
        long chapterId,
        String title,
        int sortOrder,
        String videoUrl,
        boolean freePreview,
        boolean deleted,
        OffsetDateTime deletedAt) {
}
