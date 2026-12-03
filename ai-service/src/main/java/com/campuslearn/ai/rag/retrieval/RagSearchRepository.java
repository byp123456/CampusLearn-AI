package com.campuslearn.ai.rag.retrieval;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * RAG 检索数据访问（pgvector 余弦检索 + 课程/上架/ACTIVE 过滤，§11.6/§8.2）。
 *
 * <p>事务边界：{@link #search} 声明 {@code @Transactional(readOnly = true)}，
 * 保证 {@code set_config('hnsw.ef_search', ?, true)} 与检索 SQL 在<b>同一事务/连接</b>执行
 * （is_local=true 等价 SET LOCAL，事务结束自动恢复，避免污染连接池）。
 * 远程调用（query embedding）在 {@link RagRetriever} 中、事务提交前完成（AGENTS §5.1：RPC 不入事务）。
 *
 * <p>检索参数全部走 PreparedStatement（{@code ?::vector} 文本字面量 + {@code ANY(?)} bigint 数组），
 * 不拼接用户输入。
 */
@Repository
public class RagSearchRepository {

    private static final RowMapper<RetrievedChunk> ROW_MAPPER = (rs, rowNum) -> new RetrievedChunk(
            rs.getLong("chunk_id"),
            rs.getLong("document_id"),
            rs.getLong("course_id"),
            rs.getString("title"),
            rs.getInt("chunk_no"),
            rs.getString("content"),
            rs.getDouble("similarity"));

    private final JdbcTemplate jdbcTemplate;

    public RagSearchRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 执行检索（只读事务内：先设 ef_search，再查 SQL）。
     *
     * @param query     检索参数（课程范围/topK/efSearch/上架过滤）
     * @param embedding 查询向量（1024 维，由 {@link RagRetriever} 校验）
     * @return 按 similarity 降序的 chunk（无命中为空列表）
     */
    @Transactional(readOnly = true)
    public List<RetrievedChunk> search(RetrievalQuery query, float[] embedding) {
        jdbcTemplate.queryForObject(RagSearchSql.efSearchSetup(), String.class,
                String.valueOf(query.efSearch()));

        boolean multiCourse = query.courseIds().size() > 1;
        String sql = RagSearchSql.select(multiCourse, query.onShelfOnly());
        String vectorLiteral = toVectorLiteral(embedding);
        if (multiCourse) {
            return jdbcTemplate.query(sql, ps -> {
                ps.setString(1, vectorLiteral);
                ps.setArray(2, ps.getConnection().createArrayOf(
                        "bigint", query.courseIds().toArray(new Long[0])));
                ps.setString(3, vectorLiteral);
                ps.setInt(4, query.topK());
            }, ROW_MAPPER);
        }
        return jdbcTemplate.query(sql, ps -> {
            ps.setString(1, vectorLiteral);
            ps.setLong(2, query.courseIds().isEmpty() ? -1L : query.courseIds().get(0));
            ps.setString(3, vectorLiteral);
            ps.setInt(4, query.topK());
        }, ROW_MAPPER);
    }

    /** float[] → pgvector 文本字面量（如 {@code [0.1,-0.2,...]}）。 */
    static String toVectorLiteral(float[] embedding) {
        StringBuilder sb = new StringBuilder(embedding.length * 12 + 2);
        sb.append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(embedding[i]);
        }
        return sb.append(']').toString();
    }
}
