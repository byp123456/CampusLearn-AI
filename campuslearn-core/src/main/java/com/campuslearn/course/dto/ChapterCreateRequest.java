package com.campuslearn.course.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 新增章节/课时（单层学习单元；P0 采用章节=课时模型）。
 *
 * <p>MAJ-07：{@code videoUrl} 契约 §4.7.2 为 ≤1024 的 http(s) 地址；
 * 空串/缺省表示无视频。服务端必须校验长度与协议，避免超长触发 DB 异常落 500/7001。
 */
public record ChapterCreateRequest(
        @NotBlank @Size(max = 128) String title,
        @Min(0) Integer sortOrder,
        @Size(max = 1024) @Pattern(regexp = "^$|^https?://.+", message = "视频地址必须是 http(s) URL")
        String videoUrl,
        Boolean freePreview) {
}
