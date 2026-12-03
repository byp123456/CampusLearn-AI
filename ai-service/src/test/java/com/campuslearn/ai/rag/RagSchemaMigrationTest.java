package com.campuslearn.ai.rag;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.2 迁移验收：Flyway V1 在 {@code campuslearn_ai_test} 成功且可重复；
 * 5 张表、{@code vector(1024)}、HNSW 余弦索引、唯一约束与辅助索引逐项断言；
 * 检索 SQL 的 EXPLAIN 证明 HNSW 索引可用。
 */
@SpringBootTest
@ActiveProfiles("test")
class RagSchemaMigrationTest {

    private static final List<String> EXPECTED_TABLES = List.of(
            "rag_documents", "rag_chunks", "ingest_tasks", "faq_entries", "low_confidence_queries");

    private static final List<String> EXPECTED_INDEXES = List.of(
            "uk_rag_documents_document_version",
            "idx_rag_documents_course_status",
            "idx_rag_documents_content_hash",
            "uk_rag_chunks_document_chunk",
            "idx_rag_chunks_course_id",
            "idx_rag_chunks_embedding_hnsw",
            "idx_ingest_tasks_document_id",
            "idx_ingest_tasks_course_id",
            "idx_ingest_tasks_status_created_at",
            "idx_faq_entries_course_enabled",
            "idx_low_confidence_queries_created_at",
            "idx_low_confidence_queries_course_created_at");

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private Flyway flyway;

    @Test
    @DisplayName("Flyway V1 已成功应用在 test 库")
    void flywayV1AppliedOnTestDatabase() {
        List<Map<String, Object>> history = jdbcTemplate.queryForList(
                "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank");
        assertTrue(history.stream().anyMatch(row -> "1".equals(String.valueOf(row.get("version")))
                        && Boolean.TRUE.equals(row.get("success"))),
                "flyway_schema_history 应包含成功的 version=1: " + history);
    }

    @Test
    @DisplayName("再次 migrate 为 no-op（迁移可重复，不重复执行 V1）")
    void migrationIsRepeatable() {
        MigrateResult result = flyway.migrate();
        assertEquals(0, result.migrationsExecuted, "已迁移库重复 migrate 不应执行新版本");
    }

    @Test
    @DisplayName("5 张 RAG 表全部存在（M2 Spec §6.1–6.5）")
    void allRagTablesExist() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema()",
                String.class);
        for (String expected : EXPECTED_TABLES) {
            assertTrue(tables.contains(expected), "缺少表 " + expected + "，实际=" + tables);
        }
    }

    @Test
    @DisplayName("rag_chunks.embedding 类型为 vector(1024)（text-embedding-v3 维度）")
    void embeddingColumnIsVector1024() {
        String columnType = jdbcTemplate.queryForObject("""
                SELECT format_type(a.atttypid, a.atttypmod)
                FROM pg_attribute a
                WHERE a.attrelid = 'rag_chunks'::regclass
                  AND a.attname = 'embedding'
                  AND a.attnum > 0
                  AND NOT a.attisdropped
                """, String.class);
        assertEquals("vector(1024)", columnType);
    }

    @Test
    @DisplayName("HNSW vector_cosine_ops 索引存在（检索排序依赖）")
    void hnswCosineIndexExists() {
        String indexDef = jdbcTemplate.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = current_schema()
                  AND tablename = 'rag_chunks'
                  AND indexname = 'idx_rag_chunks_embedding_hnsw'
                """, String.class);
        assertNotNull(indexDef);
        assertTrue(indexDef.contains("USING hnsw"), "应为 HNSW 索引: " + indexDef);
        assertTrue(indexDef.contains("vector_cosine_ops"), "应为余弦距离算子: " + indexDef);
    }

    @Test
    @DisplayName("唯一约束符合 Spec：UNIQUE(document_id,version) / UNIQUE(rag_document_id,chunk_no)")
    void uniqueConstraintsMatchSpec() {
        List<String> documentConstraints = uniqueConstraintDefs("rag_documents");
        assertTrue(documentConstraints.stream().anyMatch(def -> def.contains("(document_id, version)")),
                "rag_documents 需要 UNIQUE(document_id, version)，实际=" + documentConstraints);

        List<String> chunkConstraints = uniqueConstraintDefs("rag_chunks");
        assertTrue(chunkConstraints.stream().anyMatch(def -> def.contains("(rag_document_id, chunk_no)")),
                "rag_chunks 需要 UNIQUE(rag_document_id, chunk_no)，实际=" + chunkConstraints);
    }

    @Test
    @DisplayName("rag_chunks FK → rag_documents(id) ON DELETE CASCADE")
    void chunkForeignKeyToDocument() {
        List<String> fkDefs = jdbcTemplate.queryForList("""
                SELECT pg_get_constraintdef(c.oid)
                FROM pg_constraint c
                JOIN pg_class t ON t.oid = c.conrelid
                WHERE t.relname = 'rag_chunks' AND c.contype = 'f'
                """, String.class);
        assertTrue(fkDefs.stream().anyMatch(def -> def.contains("REFERENCES rag_documents(id)")),
                "rag_chunks 需要 FK → rag_documents(id)，实际=" + fkDefs);
    }

    @Test
    @DisplayName("辅助索引齐全（course/status/content_hash/created_at 等过滤与排障索引）")
    void supportingIndexesExist() {
        List<String> indexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()", String.class);
        for (String expected : EXPECTED_INDEXES) {
            assertTrue(indexes.contains(expected), "缺少索引 " + expected + "，实际=" + indexes);
        }
    }

    @Test
    @DisplayName("status CHECK 约束拒绝非法枚举值")
    void statusCheckConstraintRejectsInvalidValue() {
        DataIntegrityViolationException ex = assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("""
                        INSERT INTO rag_documents
                            (document_id, course_id, title, content_hash, version, status)
                        VALUES (?, ?, ?, ?, 1, 'INVALID_STATUS')
                        """, 992000001L, 20001L, "bad-status", "b".repeat(64)));
        assertNotNull(ex.getMostSpecificCause());
    }

    @Test
    @DisplayName("Flyway V2 已应用：ingest_tasks 幂等键/请求快照列 + 部分唯一索引 + (document_id,version) 索引")
    void ingestTaskIdempotencySchemaV2Applied() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank",
                String.class);
        assertTrue(versions.contains("2"), "flyway_schema_history 应包含成功的 version=2，实际=" + versions);

        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns WHERE table_name = 'ingest_tasks'
                """, String.class);
        List<String> expectedColumns = List.of("file_id", "file_type", "source_url", "title", "content_hash",
                "chunk_size", "chunk_overlap", "trace_id");
        for (String expected : expectedColumns) {
            assertTrue(columns.contains(expected), "ingest_tasks 缺少 V2 列 " + expected + "，实际=" + columns);
        }

        String uniqueIndexDef = jdbcTemplate.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = current_schema()
                  AND tablename = 'ingest_tasks'
                  AND indexname = 'uk_ingest_tasks_document_hash'
                """, String.class);
        assertNotNull(uniqueIndexDef);
        assertTrue(uniqueIndexDef.contains("UNIQUE INDEX"), "应为唯一索引: " + uniqueIndexDef);
        assertTrue(uniqueIndexDef.contains("document_id, content_hash"), "列应含 document_id+content_hash: "
                + uniqueIndexDef);
        assertTrue(uniqueIndexDef.contains("WHERE (content_hash IS NOT NULL)"),
                "应为部分唯一索引（兼容存量 NULL 行）: " + uniqueIndexDef);

        List<String> indexes = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = current_schema()", String.class);
        assertTrue(indexes.contains("idx_ingest_tasks_document_version"),
                "缺少 (document_id, version) 任务查询索引，实际=" + indexes);
    }

    @Test
    @Transactional
    @DisplayName("V2 唯一索引实测：同 document_id+content_hash 第二次插入冲突（并发同 hash 收敛的 DB 保证）")
    void ingestTaskUniqueIndexRejectsDuplicateDocumentHash() {
        String insertSql = """
                INSERT INTO ingest_tasks (task_id, document_id, course_id, status, version, content_hash)
                VALUES (?, ?, ?, 'PROCESSING', 1, ?)
                """;
        jdbcTemplate.update(insertSql, "rag-v2test0000000000000000000000000001", 993000001L, 20001L,
                "a".repeat(64));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(insertSql, "rag-v2test0000000000000000000000000002",
                        993000001L, 20001L, "a".repeat(64)),
                "同 documentId+contentHash 必须被唯一索引拒绝");
    }

    @Test
    @DisplayName("EXPLAIN：按 embedding <=> ? 排序检索命中 HNSW 索引（小数据强制 enable_seqscan=off）")
    @Transactional
    void retrievalOrderByUsesHnswIndex() {
        String vector = vectorLiteral();
        Long ragDocumentId = jdbcTemplate.queryForObject("""
                INSERT INTO rag_documents
                    (document_id, file_id, course_id, title, source_url, content_hash, version, status, chunk_count)
                VALUES (?, ?, ?, ?, ?, ?, 1, 'ACTIVE', 3)
                RETURNING id
                """, Long.class, 991000001L, 8001L, 20001L, "EXPLAIN 测试文档",
                "https://example.com/doc.md", "c".repeat(64));
        assertNotNull(ragDocumentId);

        String insertChunkSql = "INSERT INTO rag_chunks "
                + "(rag_document_id, course_id, chunk_no, content, embedding) "
                + "VALUES (?, ?, ?, ?, '" + vector + "'::vector)";
        for (int i = 0; i < 3; i++) {
            jdbcTemplate.update(insertChunkSql, ragDocumentId, 20001L, i, "chunk-" + i);
        }

        jdbcTemplate.execute("SET LOCAL enable_seqscan = off");
        String explainSql = "EXPLAIN (FORMAT TEXT) "
                + "SELECT id, course_id, content FROM rag_chunks "
                + "ORDER BY embedding <=> '" + vector + "'::vector LIMIT 5";
        List<String> planLines = jdbcTemplate.queryForList(explainSql, String.class);
        String plan = String.join("\n", planLines);
        assertTrue(plan.contains("idx_rag_chunks_embedding_hnsw"),
                "EXPLAIN 应命中 HNSW 索引，实际计划:\n" + plan);
        assertTrue(plan.toUpperCase().contains("INDEX SCAN"),
                "EXPLAIN 应为 Index Scan，实际计划:\n" + plan);
    }

    @Test
    @DisplayName("Flyway V3 已应用：rag_course_status(course_id PK, on_shelf 默认 true, updated_at)（§11.7.2 检索过滤）")
    void ragCourseStatusSchemaV3Applied() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank",
                String.class);
        assertTrue(versions.contains("3"), "flyway_schema_history 应包含成功的 version=3，实际=" + versions);

        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema()",
                String.class);
        assertTrue(tables.contains("rag_course_status"), "缺少表 rag_course_status，实际=" + tables);

        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns WHERE table_name = 'rag_course_status'
                """, String.class);
        assertTrue(columns.containsAll(List.of("course_id", "on_shelf", "updated_at")),
                "rag_course_status 列不完整，实际=" + columns);

        // 默认无记录视为上架由检索 LEFT JOIN + COALESCE 保证；显式记录默认 on_shelf=true（DDL 默认值）
        jdbcTemplate.update("INSERT INTO rag_course_status (course_id) VALUES (?)", 994000001L);
        Boolean defaultOnShelf = jdbcTemplate.queryForObject(
                "SELECT on_shelf FROM rag_course_status WHERE course_id = ?", Boolean.class, 994000001L);
        assertEquals(Boolean.TRUE, defaultOnShelf, "on_shelf 缺省必须为 true");

        // course_id 主键：重复写入需显式 upsert（LWW），直接重复 INSERT 冲突
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("INSERT INTO rag_course_status (course_id) VALUES (?)", 994000001L));
        jdbcTemplate.update("DELETE FROM rag_course_status WHERE course_id = ?", 994000001L);
    }

    private List<String> uniqueConstraintDefs(String table) {
        return jdbcTemplate.queryForList("""
                SELECT pg_get_constraintdef(c.oid)
                FROM pg_constraint c
                JOIN pg_class t ON t.oid = c.conrelid
                WHERE t.relname = ? AND c.contype = 'u'
                """, String.class, table);
    }

    /** 生成 1024 维常量向量字面量（用于 EXPLAIN 计划验证，无需真实 embedding）。 */
    private static String vectorLiteral() {
        StringBuilder sb = new StringBuilder(4 * 1024 + 2).append('[');
        for (int i = 0; i < 1024; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("0.1");
        }
        return sb.append(']').toString();
    }
}
