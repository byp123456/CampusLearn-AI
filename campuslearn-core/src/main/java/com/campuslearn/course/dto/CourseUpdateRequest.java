package com.campuslearn.course.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 更新课程入参（Implements.md §4.4，version 用于乐观锁）。
 */
public record CourseUpdateRequest(
        @NotBlank @Size(min = 2, max = 128) String title,
        @Size(max = 2000) String description,
        @Size(max = 512) String coverUrl,
        @NotBlank @Size(max = 32) String category,
        @Size(max = 64) String major,
        @Size(max = 10, message = "标签最多 10 个") List<@Size(max = 16) String> tags,
        @NotBlank String difficulty,
        @NotNull @Min(0) @Max(10_000_000) Integer priceCent,
        @NotNull Integer version) {
}
