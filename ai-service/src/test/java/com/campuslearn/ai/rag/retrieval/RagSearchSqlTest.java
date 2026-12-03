package com.campuslearn.ai.rag.retrieval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.5 检索 SQL 组装单测（契约 §11.6 的过滤/排序/限量口径）：
 * <ul>
 *   <li>单课程 {@code course_id = ?} / 多可访问课程 {@code course_id = ANY(?)}；</li>
 *   <li>{@code d.status='ACTIVE'} 恒在（版本化只检索 ACTIVE）；</li>
 *   <li>{@code onShelfOnly=true} 时 LEFT JOIN {@code rag_course_status} + {@code COALESCE(on_shelf, TRUE)}；</li>
 *   <li>{@code ORDER BY embedding <=> ?::vector LIMIT ?}；ef_search 用事务内 {@code set_config(..., true)}。</li>
 * </ul>
 */
class RagSearchSqlTest {

    @Test
    @DisplayName("单课程 + 上架过滤：SQL 含 ACTIVE/LEFT JOIN/COALESCE/ORDER BY/LIMIT 与 course_id = ?")
    void singleCourseWithOnShelfFilter() {
        String sql = RagSearchSql.select(false, true);
        assertTrue(sql.contains("d.status = 'ACTIVE'"), sql);
        assertTrue(sql.contains("LEFT JOIN rag_course_status s ON s.course_id = c.course_id"), sql);
        assertTrue(sql.contains("COALESCE(s.on_shelf, TRUE) = TRUE"), sql);
        assertTrue(sql.contains("c.course_id = ?"), sql);
        assertFalse(sql.contains("ANY(?)"), sql);
        assertTrue(sql.contains("ORDER BY c.embedding <=> ?::vector"), sql);
        assertTrue(sql.contains("LIMIT ?"), sql);
        assertTrue(sql.contains("1 - (c.embedding <=> ?::vector) AS similarity"), sql);
    }

    @Test
    @DisplayName("多课程（答疑 accessibleCourseIds）：SQL 用 course_id = ANY(?) 且不跨课程")
    void multiCourseUsesAnyArrayParameter() {
        String sql = RagSearchSql.select(true, true);
        assertTrue(sql.contains("c.course_id = ANY(?)"), sql);
        assertFalse(sql.contains("c.course_id = ?"), sql);
        assertTrue(sql.contains("d.status = 'ACTIVE'"), sql);
    }

    @Test
    @DisplayName("onShelfOnly=false（检索调试）：不 JOIN 课程状态、不加 COALESCE 过滤")
    void onShelfFilterOptional() {
        String sql = RagSearchSql.select(false, false);
        assertFalse(sql.contains("rag_course_status"), sql);
        assertFalse(sql.contains("COALESCE"), sql);
        assertTrue(sql.contains("d.status = 'ACTIVE'"), sql);
    }

    @Test
    @DisplayName("ef_search 使用事务内 set_config(..., is_local=true)，保证同连接检索生效")
    void efSearchSetupSqlIsTransactionLocal() {
        String sql = RagSearchSql.efSearchSetup();
        assertTrue(sql.contains("set_config('hnsw.ef_search'"), sql);
        assertTrue(sql.contains(", true)"), sql);
    }
}
