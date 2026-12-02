package com.campuslearn.course.api;

/**
 * 课程文档视图（文档 + 文件元数据）。
 */
public record CourseDocumentInfo(
        long documentId,
        long fileId,
        String title,
        String url,
        String contentType,
        long sizeBytes,
        int sortOrder,
        boolean freePreview) {
}
