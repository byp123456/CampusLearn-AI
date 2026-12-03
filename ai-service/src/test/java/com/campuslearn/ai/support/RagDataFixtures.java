package com.campuslearn.ai.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * T2.5/T2.6 检索与答疑测试的 PG 数据装填工具（真实 {@code campuslearn_ai_test} 库）。
 *
 * <p>直接 INSERT 受控 chunk/embedding，绕过 T2.4 入库管道，保证检索测试只验证检索行为本身：
 * <ul>
 *   <li>chunk embedding 由 {@link TestEmbeddingModel#deterministicVector(String)} 生成，
 *       查询文本相同 → 余弦相似度 1.0（命中）；不同文本 → 近似随机（≈0，低置信）；</li>
 *   <li>可用 {@link #insertCourseStatus} 写入 {@code rag_course_status}（上架过滤）；
 *       无记录 = 默认上架（LEFT JOIN + COALESCE）；</li>
 *   <li>{@link #cleanRagTables} 清理检索/FAQ 相关表，保证用例独立。</li>
 * </ul>
 */
public final class RagDataFixtures {

    private RagDataFixtures() {
    }

    /** 插入一个 ACTIVE/SUPERSEDED/DELETED 文档版本，返回 {@code rag_documents.id}。 */
    public static long insertDocument(JdbcTemplate jdbcTemplate, long documentId, long courseId,
                                      String title, String status) {
        return insertDocumentVersion(jdbcTemplate, documentId, courseId, title, 1, status);
    }

    /**
     * 插入指定 version 的文档版本（§11.7.1 删除保留 SUPERSEDED 审计用例需要多版本数据）。
     */
    public static long insertDocumentVersion(JdbcTemplate jdbcTemplate, long documentId, long courseId,
                                             String title, int version, String status) {
        Long id = jdbcTemplate.queryForObject("""
                INSERT INTO rag_documents
                    (document_id, file_id, course_id, title, source_url, content_hash, version, status, chunk_count)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)
                RETURNING id
                """, Long.class,
                documentId, documentId + 100000L, courseId, title,
                "https://example.com/" + documentId + ".md", contentHash(documentId + version - 1L),
                version, status);
        if (id == null) {
            throw new IllegalStateException("insert rag_documents 未返回 id");
        }
        return id;
    }

    /** 插入 chunk（embedding 以 {@code ?::vector} 文本字面量写入）。 */
    public static void insertChunk(JdbcTemplate jdbcTemplate, long ragDocumentId, long courseId,
                                   int chunkNo, String content, float[] embedding) {
        jdbcTemplate.update("""
                INSERT INTO rag_chunks (rag_document_id, course_id, chunk_no, content, embedding)
                VALUES (?, ?, ?, ?, ?::vector)
                """, ragDocumentId, courseId, chunkNo, content, vectorLiteral(embedding));
    }

    /** 写入/更新课程上架状态（LWW 语义，§11.7.2；同 course_id 幂等 upsert）。 */
    public static void insertCourseStatus(JdbcTemplate jdbcTemplate, long courseId, boolean onShelf) {
        jdbcTemplate.update("""
                INSERT INTO rag_course_status (course_id, on_shelf, updated_at)
                VALUES (?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (course_id)
                DO UPDATE SET on_shelf = EXCLUDED.on_shelf, updated_at = CURRENT_TIMESTAMP
                """, courseId, onShelf);
    }

    /** 插入 FAQ（{@code courseId=null} 表示全局），返回 FAQ id。 */
    public static long insertFaq(JdbcTemplate jdbcTemplate, Long courseId, String question,
                                 String answer, boolean enabled) {
        Long id = jdbcTemplate.queryForObject("""
                INSERT INTO faq_entries (course_id, question, answer, enabled)
                VALUES (?, ?, ?, ?)
                RETURNING id
                """, Long.class, courseId, question, answer, enabled);
        if (id == null) {
            throw new IllegalStateException("insert faq_entries 未返回 id");
        }
        return id;
    }

    /** 清理检索/答疑相关表（FK 顺序：chunks → documents；其余无依赖；T2.7 增加质量数据表）。 */
    public static void cleanRagTables(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("DELETE FROM rag_chunks");
        jdbcTemplate.update("DELETE FROM rag_documents");
        jdbcTemplate.update("DELETE FROM rag_course_status");
        jdbcTemplate.update("DELETE FROM faq_entries");
        jdbcTemplate.update("DELETE FROM low_confidence_queries");
    }

    /** float[] → pgvector 文本字面量（与生产写入同一格式）。 */
    public static String vectorLiteral(float[] embedding) {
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

    /** 本地余弦相似度（与 pgvector {@code 1 - (a <=> b)} 口径一致，均为 L2 归一化向量）。 */
    public static double cosine(float[] left, float[] right) {
        double dot = 0;
        for (int i = 0; i < left.length; i++) {
            dot += (double) left[i] * right[i];
        }
        return dot;
    }

    /** 64 位小写 hex（测试文档 content_hash，满足 V1 CHAR(64) 格式）。 */
    public static String contentHash(long seed) {
        return String.format("%064x", seed);
    }
}
