package com.campuslearn.ai.chat.quality;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;

/**
 * {@code low_confidence_queries} JDBC 落库（T2.7；Spec §6.5）。
 *
 * <p>只做数据访问：异常向上抛，由 {@code ChatService} 捕获并只记 warn（质量数据失败不得打断答疑）。
 * 值全部 PreparedStatement 绑定，不拼 SQL。
 */
@Repository
public class LowConfidenceQueryRepository {

    static final String INSERT_SQL = """
            INSERT INTO low_confidence_queries
                (trace_id, user_id, course_id, query_hash, query_preview, top_similarity, fallback_type)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public LowConfidenceQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 插入一条低置信质量数据（调用方保证 traceId/queryHash 非空、preview ≤200）。 */
    public void insert(LowConfidenceQueryRecord record) {
        jdbcTemplate.update(INSERT_SQL, ps -> {
            ps.setString(1, record.traceId());
            ps.setObject(2, record.userId(), Types.BIGINT);
            ps.setObject(3, record.courseId(), Types.BIGINT);
            ps.setString(4, record.queryHash());
            ps.setString(5, record.queryPreview());
            ps.setBigDecimal(6, record.topSimilarity());
            ps.setString(7, record.fallbackType().name());
        });
    }
}
