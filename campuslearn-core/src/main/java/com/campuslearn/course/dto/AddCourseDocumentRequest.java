package com.campuslearn.course.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 添加课程预览文档入参：先通过 /api/v1/files 上传（bizType=COURSE_DOC）得到 fileId。
 *
 * <p>MIN-04：契约 §4.6.1 要求 title 2–128。
 */
public record AddCourseDocumentRequest(
        @NotNull Long fileId,
        @NotBlank @Size(min = 2, max = 128) String title,
        @Min(0) Integer sortOrder,
        Boolean freePreview) {
}

