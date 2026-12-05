package com.campuslearn.contract;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;

/**
 * M2 T2.11/T2.12 业务契约测试的 MySQL 数据装填工具（真实 {@code campuslearn_test} 库）。
 *
 * <p>所有测试数据使用固定前缀（用户 {@code rag_*} / 课程 {@code RAG契约*} / 文件
 * {@code rag-contract*}），每例前后清理，保证与其它契约测试隔离。
 */
final class RagContractFixture {

    /** 64 位小写 hex sha256 fixture。 */
    static final String CONTENT_HASH = "a".repeat(64);
    static final String COURSE_TITLE_PREFIX = "RAG契约";
    static final String FILE_NAME_PREFIX = "rag-contract";
    static final String USERNAME_PREFIX = "rag_";

    private static final java.util.concurrent.atomic.AtomicInteger USER_SEQ =
            new java.util.concurrent.atomic.AtomicInteger();

    private RagContractFixture() {
    }

    static long insertUser(JdbcTemplate jdbcTemplate, String usernamePrefix, String role) {
        // G4-01（M4 T4.9）：users.username VARCHAR(32)：前缀截断 + UUID 前缀 + 自增序号，保证 ≤32 且唯一；
        // 不再使用 System.nanoTime()（跨运行末位可能重复，撞 uk_users_username）。
        String prefix = usernamePrefix.length() > 12 ? usernamePrefix.substring(0, 12) : usernamePrefix;
        String username = prefix + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "-" + USER_SEQ.incrementAndGet();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,status,version) "
                            + "VALUES (?,?,?,?,?,'ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
            statement.setString(5, role);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    static long insertCourse(JdbcTemplate jdbcTemplate, String title, long teacherId, String status) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,"
                            + "student_count,status,teacher_id,version) VALUES (?,?,?,?,?,0,0,?,?,0)",
                    new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "RAG 契约测试");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setString(6, status);
            statement.setLong(7, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    static long insertFile(JdbcTemplate jdbcTemplate, String fileName, String contentType,
                           String bizType, long uploaderId) {
        String url = "https://cdn.example.com/" + fileName;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO files (file_key,url,original_name,content_type,size_bytes,biz_type,uploader_id) "
                            + "VALUES (?,?,?,?,1024,?,?)", new String[]{"id"});
            statement.setString(1, "2026/12/03/" + fileName);
            statement.setString(2, url);
            statement.setString(3, FILE_NAME_PREFIX + "-" + fileName);
            statement.setString(4, contentType);
            statement.setString(5, bizType);
            statement.setLong(6, uploaderId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    static String fileUrl(String fileName) {
        return "https://cdn.example.com/" + fileName;
    }

    /** 插入 M1.6 风格课程文档（RAG 状态默认 NOT_INGESTED）。 */
    static long insertDocument(JdbcTemplate jdbcTemplate, long courseId, long fileId, String title,
                               long uploaderId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO course_documents (course_id,file_id,title,sort_order,free_preview,uploader_id) "
                            + "VALUES (?,?,?,0,0,?)", new String[]{"id"});
            statement.setLong(1, courseId);
            statement.setLong(2, fileId);
            statement.setString(3, title);
            statement.setLong(4, uploaderId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    static void markRagStatus(JdbcTemplate jdbcTemplate, long documentId, String status,
                              String ingestTaskId, String fileType, String contentHash) {
        jdbcTemplate.update("UPDATE course_documents SET rag_status=?, ingest_task_id=?, file_type=?, "
                        + "content_hash=? WHERE id=?",
                status, ingestTaskId, fileType, contentHash, documentId);
    }

    static void cleanup(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("DELETE FROM course_documents WHERE course_id IN "
                + "(SELECT id FROM courses WHERE title LIKE ?)", COURSE_TITLE_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM files WHERE original_name LIKE ?", FILE_NAME_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM courses WHERE title LIKE ?", COURSE_TITLE_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE ?", USERNAME_PREFIX + "%");
    }
}
