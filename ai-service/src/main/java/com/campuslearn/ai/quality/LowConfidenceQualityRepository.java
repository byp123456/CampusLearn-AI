package com.campuslearn.ai.quality;

import com.campuslearn.ai.fallback.FallbackType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/**
 * 低置信质量数据查询（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1/§11.9.2）。
 *
 * <p>只读数据访问（M2 的写入口在 {@code chat.quality.LowConfidenceQueryRepository}）：
 * <ul>
 *   <li>列表：按可选 {@code courseId/fallbackType/created_at 区间} 过滤，{@code id DESC} 稳定分页；</li>
 *   <li>指标：同一过滤条件（仅时间区间）COUNT，作为 {@code fallbackCount} 区间计数口径。</li>
 * </ul>
 *
 * <p>SQL 只拼接固定 WHERE 片段，参数全部 PreparedStatement 绑定；分页 LIMIT/OFFSET 有上限
 * （由 {@code QualityQueryService} 守门 pageSize 1–100、page*pageSize ≤10000，§1.5）。
 */
@Repository
public class LowConfidenceQualityRepository {

    private static final String COLUMNS =
            "id, trace_id, user_id, course_id, query_hash, query_preview, top_similarity, fallback_type, created_at";

    /** 列表 SQL 头部（EXPLAIN 回归测试引用同一口径，见 QualityExplainTest）。 */
    static final String SELECT_PAGE_PREFIX =
            "SELECT " + COLUMNS + " FROM low_confidence_queries";

    /** 区间计数 SQL 头部（指标 fallbackCount 口径）。 */
    static final String SELECT_COUNT_PREFIX = "SELECT COUNT(*) FROM low_confidence_queries";

    private static final RowMapper<LowConfidenceQueryRow> ROW_MAPPER = (rs, rowNum) -> new LowConfidenceQueryRow(
            rs.getLong("id"),
            rs.getString("trace_id"),
            rs.getObject("user_id", Long.class),
            rs.getObject("course_id", Long.class),
            rs.getString("query_hash"),
            rs.getString("query_preview"),
            rs.getBigDecimal("top_similarity"),
            FallbackType.valueOf(rs.getString("fallback_type")),
            rs.getObject("created_at", java.time.LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;

    public LowConfidenceQualityRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 分页查询（id DESC；pageSize/offset 由调用方守门）。 */
    public List<LowConfidenceQueryRow> findPage(LowConfidenceQueryFilter filter, int pageSize, int offset) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(filter, args);
        args.add(pageSize);
        args.add(offset);
        return jdbcTemplate.query(
                SELECT_PAGE_PREFIX + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                ROW_MAPPER, args.toArray());
    }

    /** 与 {@link #findPage} 相同过滤条件的总条数。 */
    public long count(LowConfidenceQueryFilter filter) {
        List<Object> args = new ArrayList<>();
        String where = buildWhere(filter, args);
        Long total = jdbcTemplate.queryForObject(SELECT_COUNT_PREFIX + where, Long.class, args.toArray());
        return total == null ? 0L : total;
    }

    /** 固定 WHERE 片段拼接（仅常量 + `?` 占位，禁止拼接用户输入）。 */
    private String buildWhere(LowConfidenceQueryFilter filter, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (filter.from() != null) {
            where.append(" AND created_at >= ?");
            args.add(filter.from());
        }
        if (filter.to() != null) {
            where.append(" AND created_at <= ?");
            args.add(filter.to());
        }
        if (filter.courseId() != null) {
            where.append(" AND course_id = ?");
            args.add(filter.courseId());
        }
        if (filter.fallbackType() != null) {
            where.append(" AND fallback_type = ?");
            args.add(filter.fallbackType().name());
        }
        return where.toString();
    }
}
