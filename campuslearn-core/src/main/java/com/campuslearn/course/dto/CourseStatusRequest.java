package com.campuslearn.course.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 课程上下架/强制下架入参（Implements.md §4.5/§10.4）。
 */
public record CourseStatusRequest(
        @NotBlank String status,
        @Size(max = 200) String reason,
        @NotNull Boolean confirm) {
}
