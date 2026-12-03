package com.campuslearn.ai.fallback;

import com.campuslearn.ai.config.AiProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 低置信/模型故障 FAQ 兜底查询（{@code Implements.md} v1.4 §11.8.1 兜底模式；T2.6 使用）。
 *
 * <p>规则（契约 §11.8.1）：
 * <ol>
 *   <li>仅 {@code enabled=true}；</li>
 *   <li>有课程范围时<b>课程级优先</b>（按 id ASC），不足 limit 条再全局回退；</li>
 *   <li>无课程范围（空列表）时只返回全局 FAQ；</li>
 *   <li>最多 {@code app.ai.fallback.faq-limit} 条（默认 3，钳制 1–10，契约 limit 1–10）。</li>
 * </ol>
 *
 * <p>M2 T2.6 只读使用；FAQ 新增/改/删（§11.8.2–11.8.4）由 T2.12 实现。
 */
@Service
public class FaqFallbackService {

    /** 契约 §11.8.1 limit 1–10。 */
    public static final int MIN_LIMIT = 1;
    public static final int MAX_LIMIT = 10;

    private static final RowMapper<FaqEntry> ROW_MAPPER = (rs, rowNum) -> new FaqEntry(
            rs.getLong("id"),
            rs.getObject("course_id", Long.class),
            rs.getString("question"),
            rs.getString("answer"));

    private final JdbcTemplate jdbcTemplate;
    private final AiProperties aiProperties;

    public FaqFallbackService(JdbcTemplate jdbcTemplate, AiProperties aiProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.aiProperties = aiProperties;
    }

    /**
     * 查询低置信兜底 FAQ。
     *
     * @param courseIds 可访问课程范围；空/null 表示只查全局 FAQ
     * @return 课程级优先、再全局补足的 FAQ 列表（最多 limit 条；可能为空）
     */
    public List<FaqEntry> findFallbackFaqs(List<Long> courseIds) {
        int limit = resolveLimit();
        List<FaqEntry> result = new ArrayList<>(limit);
        if (courseIds != null && !courseIds.isEmpty()) {
            result.addAll(courseIds.size() == 1
                    ? querySingleCourse(courseIds.get(0), limit)
                    : queryAnyCourses(courseIds, limit));
        }
        int remaining = limit - result.size();
        if (remaining > 0) {
            result.addAll(queryGlobal(remaining));
        }
        return List.copyOf(result);
    }

    private List<FaqEntry> querySingleCourse(long courseId, int limit) {
        return jdbcTemplate.query(FaqQuerySql.courseLevel(), ROW_MAPPER, courseId, limit);
    }

    private List<FaqEntry> queryAnyCourses(List<Long> courseIds, int limit) {
        return jdbcTemplate.query(FaqQuerySql.anyCourses(), ps -> {
            ps.setArray(1, ps.getConnection().createArrayOf(
                    "bigint", courseIds.toArray(new Long[0])));
            ps.setInt(2, limit);
        }, ROW_MAPPER);
    }

    private List<FaqEntry> queryGlobal(int limit) {
        return jdbcTemplate.query(FaqQuerySql.globalOnly(), ROW_MAPPER, limit);
    }

    int resolveLimit() {
        int configured = aiProperties.getFallback().getFaqLimit();
        return Math.min(Math.max(MIN_LIMIT, configured), MAX_LIMIT);
    }
}
