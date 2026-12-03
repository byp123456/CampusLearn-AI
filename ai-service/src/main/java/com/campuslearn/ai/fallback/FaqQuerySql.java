package com.campuslearn.ai.fallback;

/**
 * FAQ 兜底查询 SQL（{@code Implements.md} §11.8.1 兜底模式口径）：
 * 仅 {@code enabled=TRUE}；课程级 {@code course_id = ?} / 多可访问课程 {@code = ANY(?)}；
 * 全局 {@code course_id IS NULL}；按 {@code id ASC} 稳定顺序取 limit 条。
 *
 * <p>索引：V1 {@code idx_faq_entries_course_enabled(course_id, enabled)}（EXPLAIN 见
 * {@code RagSearchExplainTest#faqFallbackSqlUsesIndex}）。参数顺序：courseId(s) / limit。
 */
public final class FaqQuerySql {

    private static final String COLUMNS =
            "SELECT id, course_id, question, answer FROM faq_entries ";

    private FaqQuerySql() {
    }

    /** 单课程级 FAQ 查询（兜底课程级优先；courseId 为参数）。 */
    public static String courseLevel() {
        return COLUMNS + "WHERE enabled = TRUE AND course_id = ? ORDER BY id ASC LIMIT ?";
    }

    /** 多可访问课程级 FAQ 查询（答疑无 courseId 时按 accessibleCourseIds 范围；bigint[] 参数）。 */
    public static String anyCourses() {
        return COLUMNS + "WHERE enabled = TRUE AND course_id = ANY(?) ORDER BY id ASC LIMIT ?";
    }

    /** 全局 FAQ 查询（course_id IS NULL）。 */
    public static String globalOnly() {
        return COLUMNS + "WHERE enabled = TRUE AND course_id IS NULL ORDER BY id ASC LIMIT ?";
    }
}
