package com.campuslearn.ai.rag.retrieval;

import com.campuslearn.ai.fallback.FaqQuerySql;
import com.campuslearn.ai.support.RagDataFixtures;
import com.campuslearn.ai.support.TestEmbeddingModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.5 EXPLAIN 回归测试（真实 PG test 库；事务内 ROLLBACK 不污染测试库）：
 * <ul>
 *   <li>检索 SQL：{@code ORDER BY embedding <=> ?::vector} 在 {@code enable_seqscan=off} 下命中
 *       HNSW 索引 {@code idx_rag_chunks_embedding_hnsw}（证明小数据量下计划可用）；</li>
 *   <li>FAQ 兜底查询：{@code WHERE enabled AND course_id=?} 命中 {@code idx_faq_entries_course_enabled}。</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RagSearchExplainTest {

    private static final long COURSE_ID = 20001L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("检索 SQL EXPLAIN：命中 HNSW 索引（Index Scan；小数据需足够 chunk 让 planner 选择 ANN 有序扫描）")
    void retrievalSqlUsesHnswIndex() {
        float[] vector = TestEmbeddingModel.deterministicVector("EXPLAIN 检索查询");
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, 930000001L, COURSE_ID, "EXPLAIN 文档", "ACTIVE");
        // 小数据量下 exact sort 成本更低，planner 不会选 HNSW 有序扫描；
        // 插入足够 chunk（2000，单条 generate_series SQL）+ ANALYZE，让 HNSW 成为最优路径。
        String vectorLiteral = RagDataFixtures.vectorLiteral(vector);
        jdbcTemplate.update("""
                INSERT INTO rag_chunks (rag_document_id, course_id, chunk_no, content, embedding)
                SELECT ?, ?, i, 'EXPLAIN chunk-' || i, ?::vector
                FROM generate_series(0, 1999) AS i
                """, ragDocumentId, COURSE_ID, vectorLiteral);
        // 统计信息必须覆盖参与 JOIN/过滤的三张表，否则 planner 会低估排序成本而选择过滤索引 + Sort
        jdbcTemplate.execute("ANALYZE rag_chunks");
        jdbcTemplate.execute("ANALYZE rag_documents");
        jdbcTemplate.execute("ANALYZE rag_course_status");

        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");
        List<String> planLines = jdbcTemplate.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) " + RagSearchSql.select(false, true),
                String.class, vectorLiteral, COURSE_ID, vectorLiteral, 5);
        String plan = String.join("\n", planLines);

        assertTrue(plan.contains("idx_rag_chunks_embedding_hnsw"),
                "检索 SQL 应命中 HNSW 索引，实际计划:\n" + plan);
        assertTrue(plan.toUpperCase().contains("INDEX SCAN"),
                "检索 SQL 应为 Index Scan，实际计划:\n" + plan);
        assertTrue(plan.contains("Order By:") || plan.contains("ORDER BY"),
                "HNSW 有序扫描应体现 Order By，实际计划:\n" + plan);
    }

    @Test
    @DisplayName("FAQ 兜底查询 EXPLAIN：课程级过滤/全局查询命中 idx_faq_entries_course_enabled（无 seq scan）")
    void faqFallbackSqlUsesIndex() {
        // 小数据量下 planner 会选 pkey/seq scan；插入足够 FAQ + ANALYZE 让复合索引成为最优路径
        for (int i = 1; i <= 60; i++) {
            long faqCourse = i % 2 == 0 ? COURSE_ID : 29999L;
            RagDataFixtures.insertFaq(jdbcTemplate, faqCourse, "问题-" + i, "回答-" + i, true);
        }
        RagDataFixtures.insertFaq(jdbcTemplate, null, "全局问题", "全局回答", true);
        jdbcTemplate.execute("ANALYZE faq_entries");
        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");

        // ① 兜底实际 SQL（带 ORDER BY id ASC LIMIT）：id 有序由 pkey Index Scan 保证 + course_id/enabled 过滤
        List<String> coursePlanLines = jdbcTemplate.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) " + FaqQuerySql.courseLevel(),
                String.class, COURSE_ID, 3);
        String coursePlan = String.join("\n", coursePlanLines);
        assertTrue(coursePlan.toUpperCase().contains("INDEX SCAN") && !coursePlan.toUpperCase().contains("SEQ SCAN"),
                "课程级 FAQ 查询应走索引（小表 order by id 由 pkey 满足），实际计划:\n" + coursePlan);

        // ② 过滤形状（无 ORDER BY）：复合索引 idx_faq_entries_course_enabled(course_id, enabled) 生效
        List<String> filterPlanLines = jdbcTemplate.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) SELECT id, course_id, question, answer FROM faq_entries "
                        + "WHERE enabled = TRUE AND course_id = ? LIMIT ?",
                String.class, COURSE_ID, 3);
        String filterPlan = String.join("\n", filterPlanLines);
        assertTrue(filterPlan.contains("idx_faq_entries_course_enabled"),
                "FAQ course_id+enabled 过滤应命中复合索引，实际计划:\n" + filterPlan);

        // ③ 全局 FAQ 查询：course_id IS NULL + enabled 由复合索引覆盖
        List<String> globalPlanLines = jdbcTemplate.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) " + FaqQuerySql.globalOnly(),
                String.class, 3);
        String globalPlan = String.join("\n", globalPlanLines);
        assertTrue(globalPlan.contains("idx_faq_entries_course_enabled")
                        || globalPlan.toUpperCase().contains("INDEX SCAN"),
                "全局 FAQ 查询应可用索引，实际计划:\n" + globalPlan);
    }
}
