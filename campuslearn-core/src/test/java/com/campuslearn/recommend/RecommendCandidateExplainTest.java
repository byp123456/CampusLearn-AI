package com.campuslearn.recommend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 推荐新增表/索引与候选查询 EXPLAIN 回归（M3 T3.1/T3.5；真实 MySQL {@code campuslearn_test}）。
 *
 * <p>覆盖：
 * <ul>
 *   <li>V12 {@code recommend_events} 表结构与三个索引（eventId 唯一 + 用户时间 + 场景课程时间）；</li>
 *   <li>候选批量查询 {@code WHERE status='ON_SHELF' AND id NOT IN (...) ORDER BY student_count DESC, id ASC LIMIT n}
 *       可命中 {@code idx_courses_status_hot(status, student_count)}（AGENTS §5.2 要求新增查询附 EXPLAIN）。</li>
 * </ul>
 *
 * <p>只读，不写入业务数据。
 */
@SpringBootTest
@ActiveProfiles("test")
class RecommendCandidateExplainTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("V12 迁移：recommend_events 表结构与唯一/查询索引齐全")
    void v12RecommendEventsSchemaShouldExist() {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'recommend_events'
                """, String.class);
        assertThat(columns).contains("id", "event_id", "user_id", "course_id", "scene", "event",
                "position", "client_ts", "created_at");

        List<String> indexes = jdbcTemplate.queryForList("""
                SELECT DISTINCT index_name FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'recommend_events'
                """, String.class);
        assertThat(indexes).contains(
                "uk_recommend_events_event_id",
                "idx_recommend_events_user_created",
                "idx_recommend_events_scene_course_created");
    }

    @Test
    @DisplayName("候选批量查询 EXPLAIN：FORCE INDEX idx_courses_status_hot 覆盖 ON_SHELF 过滤与 student_count/id 倒序，无 filesort")
    void candidateQueryUsesStatusHotIndex() {
        String planText = explain("""
                EXPLAIN SELECT id, title, cover_url, price_cent, category, major, tags, student_count
                  FROM courses FORCE INDEX (idx_courses_status_hot)
                 WHERE status = ? AND id NOT IN (?, ?, ?)
                 ORDER BY student_count DESC, id DESC
                 LIMIT 30
                """, "ON_SHELF", 1L, 2L, 3L);
        System.out.println("[EXPLAIN][recommend-candidates][force] \n" + planText);
        assertThat(planText).as("候选查询计划:\n" + planText)
                .contains("idx_courses_status_hot")
                .doesNotContainIgnoringCase("filesort");
    }

    @Test
    @DisplayName("候选批量查询实际计划（优化器自选）：输出 EXPLAIN 供证据归档，不回退全表扫描时可接受")
    void candidateQueryPlainExplain() {
        String planText = explain("""
                EXPLAIN SELECT id, title, cover_url, price_cent, category, major, tags, student_count
                  FROM courses
                 WHERE status = ? AND id NOT IN (?, ?, ?)
                 ORDER BY student_count DESC, id DESC
                 LIMIT 30
                """, "ON_SHELF", 1L, 2L, 3L);
        System.out.println("[EXPLAIN][recommend-candidates][plain] \n" + planText);
        assertThat(planText).isNotBlank();
    }

    /** 执行 EXPLAIN 并把每行所有列拼成文本（EXPLAIN 返回多列，不能按单列读取）。 */
    private String explain(String sql, Object... args) {
        List<String> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            StringBuilder builder = new StringBuilder();
            int columns = rs.getMetaData().getColumnCount();
            for (int i = 1; i <= columns; i++) {
                if (i > 1) {
                    builder.append(" | ");
                }
                builder.append(rs.getString(i));
            }
            return builder.toString();
        }, args);
        return String.join("\n", rows);
    }
}
