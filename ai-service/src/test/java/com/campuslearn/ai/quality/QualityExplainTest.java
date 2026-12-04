package com.campuslearn.ai.quality;

import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.support.RagDataFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M3 T3.7 质量台 SQL EXPLAIN 回归测试（真实 PG test 库；{@code @Transactional} 回滚不污染测试库）。
 *
 * <p>覆盖新增查询（AGENTS §5.2：新增/修改查询必须附 EXPLAIN）：
 * <ul>
 *   <li>低置信列表分页：{@code created_at 区间 + course_id + fallback_type} 过滤 + {@code id DESC}
 *       LIMIT/OFFSET；断言命中索引、无 Seq Scan；</li>
 *   <li>指标 {@code fallbackCount} 区间计数：{@code created_at} 区间 COUNT；断言命中索引、无 Seq Scan。</li>
 * </ul>
 *
 * <p>计划打印到 Surefire {@code <system-out>}，归档到 {@code docs/evidence/self-M3-backend-quality.md}。
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class QualityExplainTest {

    private static final long COURSE_ID = 20001L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("低置信分页 EXPLAIN：created_at 区间 + course_id + fallback_type + id DESC 命中索引，无 Seq Scan")
    void lowConfidenceListUsesIndex() {
        seedLowConfidenceRows(400);
        jdbcTemplate.execute("ANALYZE low_confidence_queries");
        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");

        String listSql = """
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT id, trace_id, user_id, course_id, query_hash, query_preview,
                       top_similarity, fallback_type, created_at
                  FROM low_confidence_queries
                 WHERE 1 = 1
                   AND created_at >= ?
                   AND created_at <= ?
                   AND course_id = ?
                   AND fallback_type = ?
                 ORDER BY id DESC
                 LIMIT ? OFFSET ?
                """;
        List<String> planLines = jdbcTemplate.queryForList(listSql, String.class,
                LocalDateTime.now().minusDays(7), LocalDateTime.now().plusDays(1),
                COURSE_ID, FallbackType.FAQ.name(), 10, 0);
        String plan = String.join("\n", planLines);
        System.out.println("[EXPLAIN][quality-low-confidence][list]\n" + plan);

        assertFalse(plan.toUpperCase().contains("SEQ SCAN"), "低置信分页查询不应全表扫描，实际计划:\n" + plan);
        assertTrue(plan.toUpperCase().contains("INDEX"), "低置信分页查询应命中索引，实际计划:\n" + plan);
    }

    @Test
    @DisplayName("指标区间计数 EXPLAIN：created_at 区间 COUNT 命中时间索引，无 Seq Scan")
    void metricsFallbackCountUsesIndex() {
        seedLowConfidenceRows(400);
        jdbcTemplate.execute("ANALYZE low_confidence_queries");
        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");

        List<String> planLines = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                SELECT COUNT(*) FROM low_confidence_queries
                 WHERE 1 = 1 AND created_at >= ? AND created_at <= ?
                """, String.class, LocalDateTime.now().minusDays(7), LocalDateTime.now().plusDays(1));
        String plan = String.join("\n", planLines);
        System.out.println("[EXPLAIN][quality-metrics][fallback-count]\n" + plan);

        assertFalse(plan.toUpperCase().contains("SEQ SCAN"), "指标区间计数不应全表扫描，实际计划:\n" + plan);
        assertTrue(plan.toUpperCase().contains("INDEX"), "指标区间计数应命中时间索引，实际计划:\n" + plan);
    }

    private void seedLowConfidenceRows(int count) {
        jdbcTemplate.update("""
                INSERT INTO low_confidence_queries
                    (trace_id, user_id, course_id, query_hash, query_preview, top_similarity,
                     fallback_type, created_at)
                SELECT 'trace-explain-' || i,
                       10000 + i,
                       CASE WHEN i % 2 = 0 THEN ? ELSE ? END,
                       lpad(to_hex(i), 64, '0'),
                       '脱敏预览-' || i,
                       round((i % 100)::numeric / 100, 4),
                       CASE WHEN i % 3 = 0 THEN 'NONE' ELSE 'FAQ' END,
                       CURRENT_TIMESTAMP - (i || ' minutes')::interval
                  FROM generate_series(1, ?) AS i
                """, COURSE_ID, 29999L, count);
        jdbcTemplate.execute("ANALYZE low_confidence_queries");
    }
}
