package com.campuslearn.course.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 章节排序（按给定顺序重排 sort_order）。
 *
 * <p>MAJ-01：非空 + 去重（元素 {@code @NotNull}）+ 单次上限 200；
 * 必须与该课程全部未删除章节的 id 集合完全一致（数量 + 集合）。
 */
public record ChapterReorderRequest(
        @NotEmpty @Size(max = 200) List<@NotNull Long> chapterIds) {
}
