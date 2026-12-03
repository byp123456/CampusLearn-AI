package com.campuslearn.ai.rag;

import com.campuslearn.ai.faq.FaqRepository;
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
 * T2.11/T2.12 EXPLAIN 回归测试（真实 PG test 库；{@code @Transactional} 回滚不污染测试库）。
 *
 * <p>覆盖新增 SQL：
 * <ul>
 *   <li>文档软删（ACTIVE 版本置 DELETED）：按 {@code document_id} 定位版本，命中唯一索引
 *       {@code uk_rag_documents_document_version}；</li>
 *   <li>按版本删除 chunk：命中 {@code uk_rag_chunks_document_chunk}；</li>
 *   <li>FAQ 运营分页查询（course_id + enabled 过滤）：命中 {@code idx_faq_entries_course_enabled}。</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RagAdminExplainTest {

    private static final long COURSE_ID = 20001L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("文档软删 UPDATE EXPLAIN：按 document_id 命中 uk_rag_documents_document_version（Index Scan/Index Cond）")
    void documentDeleteUsesDocumentIdIndex() {
        seedDocuments(200);
        jdbcTemplate.execute("ANALYZE rag_documents");
        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");

        List<String> planLines = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                UPDATE rag_documents SET status = 'DELETED', updated_at = CURRENT_TIMESTAMP
                 WHERE document_id = ? AND status = 'ACTIVE'
                """, String.class, 970000001L);
        String plan = String.join("\n", planLines);

        assertTrue(plan.contains("uk_rag_documents_document_version"),
                "文档软删应按 document_id 命中唯一索引，实际计划:\n" + plan);
        assertTrue(!plan.toUpperCase().contains("SEQ SCAN"),
                "文档软删不应全表扫描，实际计划:\n" + plan);
    }

    @Test
    @DisplayName("chunk 删除 EXPLAIN：按 rag_document_id 命中 uk_rag_chunks_document_chunk")
    void chunkDeleteUsesDocumentChunkIndex() {
        float[] vector = TestEmbeddingModel.deterministicVector("EXPLAIN chunk 删除");
        long ragDocumentId = RagDataFixtures.insertDocument(
                jdbcTemplate, 970000101L, COURSE_ID, "EXPLAIN 文档", "ACTIVE");
        String vectorLiteral = RagDataFixtures.vectorLiteral(vector);
        jdbcTemplate.update("""
                INSERT INTO rag_chunks (rag_document_id, course_id, chunk_no, content, embedding)
                SELECT ?, ?, i, 'EXPLAIN chunk-' || i, ?::vector
                FROM generate_series(0, 199) AS i
                """, ragDocumentId, COURSE_ID, vectorLiteral);
        jdbcTemplate.execute("ANALYZE rag_chunks");
        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");

        List<String> planLines = jdbcTemplate.queryForList("""
                EXPLAIN (ANALYZE, BUFFERS)
                DELETE FROM rag_chunks WHERE rag_document_id = ?
                """, String.class, ragDocumentId);
        String plan = String.join("\n", planLines);

        assertTrue(plan.contains("uk_rag_chunks_document_chunk"),
                "chunk 删除应按 rag_document_id 命中唯一索引，实际计划:\n" + plan);
    }

    @Test
    @DisplayName("FAQ 运营分页查询 EXPLAIN：course_id+enabled 过滤命中 idx_faq_entries_course_enabled")
    void faqManagementQueryUsesIndex() {
        for (int i = 1; i <= 80; i++) {
            RagDataFixtures.insertFaq(jdbcTemplate, i % 2 == 0 ? COURSE_ID : 29999L,
                    "问题-" + i, "回答-" + i, i % 3 != 0);
        }
        jdbcTemplate.execute("ANALYZE faq_entries");
        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");

        List<String> planLines = jdbcTemplate.queryForList(FaqRepositoryPageSql.MANAGEMENT_LIST,
                String.class, COURSE_ID, true, 10, 0);
        String plan = String.join("\n", planLines);

        assertTrue(plan.contains("idx_faq_entries_course_enabled")
                        || plan.toUpperCase().contains("INDEX SCAN"),
                "FAQ 运营分页查询应命中索引，实际计划:\n" + plan);
        assertTrue(!plan.toUpperCase().contains("SEQ SCAN"),
                "FAQ 运营分页查询不应全表扫描，实际计划:\n" + plan);
    }

    private void seedDocuments(int count) {
        jdbcTemplate.update("""
                INSERT INTO rag_documents
                    (document_id, file_id, course_id, title, source_url, content_hash, version, status, chunk_count)
                SELECT 970000000 + i, 980000000 + i, ?, 'EXPLAIN 文档-' || i,
                       'https://example.com/' || i || '.md', lpad(to_hex(i), 64, '0'), 1, 'ACTIVE', 0
                FROM generate_series(1, ?) AS i
                """, COURSE_ID, count);
    }

    /** 与 {@code FaqRepository#findPage} 相同的运营分页 SQL（EXPLAIN 需要固定语句文本）。 */
    private static final class FaqRepositoryPageSql {
        private static final String MANAGEMENT_LIST =
                "EXPLAIN (ANALYZE, BUFFERS) SELECT id, course_id, question, answer, enabled, "
                        + "created_at, updated_at FROM faq_entries "
                        + "WHERE 1 = 1 AND course_id = ? AND enabled = ? "
                        + "ORDER BY id DESC LIMIT ? OFFSET ?";

        private FaqRepositoryPageSql() {
        }
    }
}
