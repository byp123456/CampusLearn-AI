package com.campuslearn.ai.rag.retrieval;

/**
 * 检索 SQL 组装（契约 §11.6 / §8.2，避免 SQL 散落在 Repository 内难以复核）。
 *
 * <p>口径：
 * <ul>
 *   <li>只检索 {@code rag_documents.status='ACTIVE'} 版本（旧版本 SUPERSEDED/DELETED 不返回）；</li>
 *   <li>课程范围：单课程 {@code course_id = ?}；多课程 {@code course_id = ANY(?)}（答疑 accessibleCourseIds）；</li>
 *   <li>上架过滤：LEFT JOIN {@code rag_course_status} + {@code COALESCE(on_shelf, TRUE)}，
 *       无记录默认上架（V3 迁移约定，§11.7.2 同步后生效）；</li>
 *   <li>排序：{@code ORDER BY embedding <=> ?::vector}（HNSW 余弦距离索引）；</li>
 *   <li>ef_search 通过事务内 {@code set_config(..., is_local=true)} 设置，保证与检索同一连接。</li>
 * </ul>
 *
 * <p>参数顺序固定：queryVector / courseId(s) / [仅一次 queryVector] / limit —— 第二个
 * {@code ?::vector} 出现在 ORDER BY，与 SELECT 中相似度表达式共用同一 query 向量。
 */
final class RagSearchSql {

    private static final String COLUMNS = """
            SELECT c.id             AS chunk_id,
                   d.document_id    AS document_id,
                   c.course_id      AS course_id,
                   d.title          AS title,
                   c.chunk_no       AS chunk_no,
                   c.content        AS content,
                   1 - (c.embedding <=> ?::vector) AS similarity
            """;

    private RagSearchSql() {
    }

    /**
     * @param multiCourse true=多课程范围（{@code = ANY(?)}）；false=单课程（{@code = ?}）
     * @param onShelfOnly true=过滤下架课程（LEFT JOIN + COALESCE）
     */
    static String select(boolean multiCourse, boolean onShelfOnly) {
        StringBuilder sql = new StringBuilder(COLUMNS);
        sql.append("FROM rag_chunks c\n")
                .append("JOIN rag_documents d ON d.id = c.rag_document_id\n");
        if (onShelfOnly) {
            sql.append("LEFT JOIN rag_course_status s ON s.course_id = c.course_id\n");
        }
        sql.append("WHERE d.status = 'ACTIVE'\n")
                .append("  AND c.course_id = ").append(multiCourse ? "ANY(?)" : "?").append('\n');
        if (onShelfOnly) {
            sql.append("  AND COALESCE(s.on_shelf, TRUE) = TRUE\n");
        }
        sql.append("ORDER BY c.embedding <=> ?::vector\n")
                .append("LIMIT ?");
        return sql.toString();
    }

    /**
     * 事务内设置 HNSW 检索深度（is_local=true = SET LOCAL，事务结束自动恢复）。
     *
     * <p>第二参数显式 {@code ::text}：{@code set_config(setting, new_value text, is_local bool)}，
     * 直接绑定 int 会因函数签名不匹配报 {@code function set_config(unknown, integer, boolean) does not exist}。
     */
    static String efSearchSetup() {
        return "SELECT set_config('hnsw.ef_search', ?::text, true)";
    }
}
