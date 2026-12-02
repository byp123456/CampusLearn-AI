package com.campuslearn.course.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 更新章节/课时（空字段表示不修改）。
 *
 * <p>MAJ-07：{@code videoUrl} 契约 §4.7.2 为 ≤1024 的 http(s) 地址；空串表示清空视频。
 */
public record ChapterUpdateRequest(
        @Size(max = 128) String title,
        @Min(0) Integer sortOrder,
        @Size(max = 1024) @Pattern(regexp = "^$|^https?://.+", message = "视频地址必须是 http(s) URL")
        String videoUrl,
        Boolean freePreview) {
}
