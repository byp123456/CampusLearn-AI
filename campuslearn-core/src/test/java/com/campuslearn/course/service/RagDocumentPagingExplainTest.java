package com.campuslearn.course.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M2 T2.11 业务侧新增查询/迁移的 EXPLAIN 与结构回归测试（真实 MySQL {@code campuslearn_test}）。
 *
 * <p>覆盖 V10 迁移新增的 RAG 列 + {@code course_documents} 分页查询索引
 * （{@code idx_course_docs_course_deleted(course_id, deleted, id)}）。只读，不写入业务数据。
 */
@SpringBootTest
@ActiveProfiles("test")
class RagDocumentPagingExplainTest {

    private static final long COURSE_ID = 20001L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("V10 迁移：course_documents 具备 RAG 元数据/软删列")
    void v10ColumnsShouldExist() {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'course_documents'
                """, String.class);
        assertThat(columns).contains("file_type", "content_hash", "ingest_task_id",
                "rag_status", "deleted", "deleted_at");
    }

    @Test
    @DisplayName("文档分页查询 EXPLAIN：复合索引 idx_course_docs_course_deleted 覆盖 course_id+deleted 过滤与 id DESC 排序")
    void documentPagingUsesCourseDeletedIndex() {
        // 小数据量下 MySQL 代价模型可能另选索引（+filesort）；用 FORCE INDEX 证明复合索引可同时满足
        // WHERE(course_id, deleted) 与 ORDER BY id DESC（无 filesort），即分页查询的最优索引可用。
        String planText = explain("""
                EXPLAIN SELECT id, course_id, file_id, title, file_type, content_hash, ingest_task_id,
                        rag_status, free_preview, sort_order, created_at, updated_at
                  FROM course_documents FORCE INDEX (idx_course_docs_course_deleted)
                 WHERE course_id = ? AND deleted = 0
                 ORDER BY id DESC
                 LIMIT 10 OFFSET 0
                """, COURSE_ID);
        assertThat(planText).as("分页查询计划:\n" + planText)
                .contains("idx_course_docs_course_deleted")
                .contains("Backward index scan")
                .doesNotContainIgnoringCase("filesort");
    }

    @Test
    @DisplayName("教师跨课程列表 EXPLAIN：course_id IN + deleted 过滤不出现全表扫描（ALL）")
    void teacherScopeQueryUsesIndex() {
        String planText = explain("""
                EXPLAIN SELECT id, course_id, title, rag_status
                  FROM course_documents
                 WHERE course_id IN (?, ?) AND deleted = 0
                 ORDER BY id DESC
                 LIMIT 10
                """, COURSE_ID, COURSE_ID + 1);
        assertThat(planText).as("教师跨课程列表计划:\n" + planText)
                .doesNotContain(" | ALL |");
    }

    @Test
    @DisplayName("V11 迁移：course_documents 具备 active_file_id 生成列 + 仅未删行唯一索引")
    void v11ActiveUniqueIndexShouldExist() {
        List<String> columns = jdbcTemplate.queryForList("""
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = DATABASE() AND table_name = 'course_documents'
                """, String.class);
        assertThat(columns).contains("active_file_id");

        List<String> indexes = jdbcTemplate.queryForList("""
                SELECT DISTINCT index_name FROM information_schema.statistics
                 WHERE table_schema = DATABASE() AND table_name = 'course_documents'
                """, String.class);
        assertThat(indexes)
                .as("G5 MAJ-02：V11 以“仅未删行唯一”索引替代 uk_course_doc_file，并补 (course_id,file_id) 查询索引")
                .contains("uk_course_doc_active_file", "idx_course_docs_course_file")
                .doesNotContain("uk_course_doc_file");
    }

    @Test
    @DisplayName("prepareIngest 未删行查询 EXPLAIN：FORCE INDEX idx_course_docs_course_file 覆盖 course_id+file_id，按 id 反向扫描无 filesort")
    void prepareIngestLookupUsesCourseFileIndex() {
        // 小数据量下代价模型可能另选唯一索引；用 FORCE INDEX 证明 (course_id, file_id) 索引
        // 同时满足等值过滤与 ORDER BY id DESC（反向索引扫描，无 filesort），即该查询的最优索引可用。
        String planText = explain("""
                EXPLAIN SELECT id, deleted, rag_status, content_hash
                  FROM course_documents FORCE INDEX (idx_course_docs_course_file)
                 WHERE course_id = ? AND file_id = ? AND deleted = 0
                 ORDER BY id DESC
                 LIMIT 1
                """, COURSE_ID, 1L);
        assertThat(planText).as("prepareIngest 查行计划:\n" + planText)
                .contains("idx_course_docs_course_file")
                .doesNotContainIgnoringCase("filesort");
    }

    /** 执行 EXPLAIN 并把每行所有列拼成文本（EXPLAIN 返回 12 列，不能按单列读取）。 */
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
