package com.campuslearn.ai.faq;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * FAQ 数据访问（{@code faq_entries}，V1 迁移 / {@code Implements.md} §11.8）。
 *
 * <p>查询口径：
 * <ul>
 *   <li>兜底模式：仅 {@code enabled=TRUE}；课程级（{@code course_id=?}）→ 全局（{@code course_id IS NULL}，
 *       全局也由调用方决定是否回退）；按 {@code id ASC} 取 limit 条（命中
 *       {@code idx_faq_entries_course_enabled(course_id, enabled)}）；</li>
 *   <li>运营模式：按 {@code courseId}/{@code enabled} 过滤（可含禁用/跨课程），{@code id DESC} 稳定分页。</li>
 * </ul>
 */
@Repository
public class FaqRepository {

    private static final String COLUMNS =
            "id, course_id, question, answer, enabled, created_at, updated_at";

    private static final RowMapper<FaqRecord> ROW_MAPPER = (rs, rowNum) -> new FaqRecord(
            rs.getLong("id"),
            rs.getObject("course_id", Long.class),
            rs.getString("question"),
            rs.getString("answer"),
            rs.getBoolean("enabled"),
            rs.getObject("created_at", java.time.LocalDateTime.class),
            rs.getObject("updated_at", java.time.LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;

    public FaqRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // ------------------------------------------------------------------ 兜底模式

    /** 课程级启用 FAQ（id ASC，limit 条）。 */
    public List<FaqRecord> findEnabledCourseLevel(long courseId, int limit) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM faq_entries "
                        + "WHERE enabled = TRUE AND course_id = ? ORDER BY id ASC LIMIT ?",
                ROW_MAPPER, courseId, limit);
    }

    /** 全局启用 FAQ（id ASC，limit 条）。 */
    public List<FaqRecord> findEnabledGlobal(int limit) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM faq_entries "
                        + "WHERE enabled = TRUE AND course_id IS NULL ORDER BY id ASC LIMIT ?",
                ROW_MAPPER, limit);
    }

    // ------------------------------------------------------------------ 运营模式（分页）

    /** 运营分页查询（courseId/enabled 可选；id DESC 稳定分页）。 */
    public List<FaqRecord> findPage(Long courseId, Boolean enabled, int pageSize, int offset) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(courseId, enabled, args);
        args.add(pageSize);
        args.add(offset);
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM faq_entries" + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                ROW_MAPPER, args.toArray());
    }

    /** 运营分页总数（与 {@link #findPage} 同一过滤条件）。 */
    public long count(Long courseId, Boolean enabled) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(courseId, enabled, args);
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM faq_entries" + where, Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    private String buildWhere(Long courseId, Boolean enabled, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (courseId != null) {
            where.append(" AND course_id = ?");
            args.add(courseId);
        }
        if (enabled != null) {
            where.append(" AND enabled = ?");
            args.add(enabled);
        }
        return where.toString();
    }

    // ------------------------------------------------------------------ 写操作

    /** 新增 FAQ（RETURNING 完整行，便于响应 enabled/updatedAt）。 */
    public FaqRecord insert(Long courseId, String question, String answer, boolean enabled) {
        List<FaqRecord> rows = jdbcTemplate.query(
                "INSERT INTO faq_entries (course_id, question, answer, enabled) VALUES (?, ?, ?, ?) "
                        + "RETURNING " + COLUMNS,
                ROW_MAPPER, courseId, question, answer, enabled);
        return firstOrThrow(rows, "新增 FAQ 未返回行");
    }

    /** 全量覆盖更新（courseId=enabled/description 语义见契约 §11.8.3）；不存在返回 empty。 */
    public Optional<FaqRecord> update(long faqId, Long courseId, String question, String answer,
                                      boolean enabled) {
        List<FaqRecord> rows = jdbcTemplate.query(
                "UPDATE faq_entries SET course_id = ?, question = ?, answer = ?, enabled = ?, "
                        + "updated_at = CURRENT_TIMESTAMP WHERE id = ? RETURNING " + COLUMNS,
                ROW_MAPPER, courseId, question, answer, enabled, faqId);
        return rows.stream().findFirst();
    }

    /** 物理删除（V1 无软删列）；返回受影响行数。 */
    public int delete(long faqId) {
        return jdbcTemplate.update("DELETE FROM faq_entries WHERE id = ?", faqId);
    }

    public Optional<FaqRecord> findById(long faqId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM faq_entries WHERE id = ?", ROW_MAPPER, faqId)
                .stream().findFirst();
    }

    private static FaqRecord firstOrThrow(List<FaqRecord> rows, String message) {
        return rows.stream().findFirst()
                .orElseThrow(() -> new IllegalStateException(message));
    }
}
