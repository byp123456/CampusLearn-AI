package com.campuslearn.course.vo;

/**
 * 课程预览文档 VO：URL 为公开直链（Bucket 公共读）。
 */
public record CourseDocumentVO(
        long documentId,
        long fileId,
        String title,
        String url,
        String contentType,
        long sizeBytes,
        int sortOrder,
        boolean freePreview) {
}

