package com.campuslearn.ai.rag.ingest;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * RAG 入库数据访问（{@code ingest_tasks} / {@code rag_documents} / {@code rag_chunks}）。
 *
 * <p>事务边界在调用方（{@code RagIngestRegistrar}/{@code RagIngestWriteService}），本类不声明事务，
 * 以便“登记事务”与“成功写入事务”各自原子：
 * <ul>
 *   <li>同 hash 并发登记：{@code INSERT ... ON CONFLICT DO NOTHING} + 唯一索引
 *       {@code uk_ingest_tasks_document_hash} 收敛到同一任务（冲突后回查）；</li>
 *   <li>不同 hash 并发写入：{@code pg_advisory_xact_lock(document_id)} 串行化版本分配，
 *       版本号在成功事务内按 {@code max(version)+1} 重新计算，避免唯一约束冲突导致半写；</li>
 *   <li>同文档写路径统一加锁顺序「先 {@code pg_advisory_xact_lock(document_id)}、后任务行锁」，
 *       登记事务（{@link RagIngestRegistrar}）与成功写入事务（{@link RagIngestWriteService}）一致，
 *       避免 ABBA 死锁；回放重新激活（A→B→A）也在该文档锁内完成状态切换。</li>
 * </ul>
 */
@Slf4j
@Repository
public class RagIngestRepository {

    private static final String TASK_COLUMNS = """
            task_id, document_id, course_id, file_id, file_type, source_url, title, content_hash,
            status, fail_code, chunk_count, retryable, version, chunk_size, chunk_overlap, trace_id,
            created_at, updated_at
            """;

    private static final RowMapper<IngestTask> TASK_ROW_MAPPER = (rs, rowNum) -> new IngestTask(
            rs.getString("task_id"),
            rs.getLong("document_id"),
            rs.getLong("course_id"),
            rs.getObject("file_id", Long.class),
            parseFileType(rs.getString("file_type")),
            rs.getString("source_url"),
            rs.getString("title"),
            trimToNull(rs.getString("content_hash")),
            IngestStatus.fromDb(rs.getString("status")),
            parseFailCode(rs.getString("fail_code")),
            rs.getInt("chunk_count"),
            rs.getBoolean("retryable"),
            rs.getInt("version"),
            rs.getInt("chunk_size"),
            rs.getInt("chunk_overlap"),
            rs.getString("trace_id"),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbcTemplate;

    public RagIngestRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // ---------------------------------------------------------------------
    // ingest_tasks
    // ---------------------------------------------------------------------

    public Optional<IngestTask> findTask(String taskId) {
        List<IngestTask> rows = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM ingest_tasks WHERE task_id = ?",
                TASK_ROW_MAPPER, taskId);
        return rows.stream().findFirst();
    }

    /** 锁定任务行（成功写入事务内），防止与重置/失败落定并发覆盖。 */
    public Optional<IngestTask> findTaskForUpdate(String taskId) {
        List<IngestTask> rows = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS + " FROM ingest_tasks WHERE task_id = ? FOR UPDATE",
                TASK_ROW_MAPPER, taskId);
        return rows.stream().findFirst();
    }

    public Optional<IngestTask> findTaskByDocumentAndHash(long documentId, String contentHash) {
        List<IngestTask> rows = jdbcTemplate.query(
                "SELECT " + TASK_COLUMNS
                        + " FROM ingest_tasks WHERE document_id = ? AND content_hash = ?",
                TASK_ROW_MAPPER, documentId, contentHash);
        return rows.stream().findFirst();
    }

    /**
     * 幂等登记：同 (document_id, content_hash) 已存在时静默不插入（由唯一索引收敛）。
     *
     * @return true=插入成功（新任务）；false=并发冲突，调用方须回查已有任务
     */
    public boolean insertTaskIfAbsent(NewIngestTask task) {
        int inserted = jdbcTemplate.update("""
                INSERT INTO ingest_tasks
                    (task_id, document_id, course_id, file_id, file_type, source_url, title,
                     content_hash, status, chunk_count, retryable, version, chunk_size, chunk_overlap, trace_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PROCESSING', 0, FALSE, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                task.taskId(), task.documentId(), task.courseId(), task.fileId(),
                task.fileType().name(), task.sourceUrl(), task.title(), task.contentHash(),
                task.version(), task.chunkSize(), task.chunkOverlap(), task.traceId());
        return inserted == 1;
    }

    /**
     * FAILED(retryable=true) → PROCESSING 原地重跑（taskId/version 不变，契约 §11.4 幂等规则 2）。
     *
     * @return true=重置成功；false=已被并发请求重置/已非可重试态
     */
    public boolean resetFailedToProcessing(String taskId) {
        int updated = jdbcTemplate.update("""
                UPDATE ingest_tasks
                   SET status = 'PROCESSING', fail_code = NULL, retryable = FALSE,
                       error_message = NULL, chunk_count = 0, updated_at = CURRENT_TIMESTAMP
                 WHERE task_id = ? AND status = 'FAILED' AND retryable = TRUE
                """, taskId);
        return updated == 1;
    }

    public int updateTaskSuccess(String taskId, int chunkCount, int version) {
        return jdbcTemplate.update("""
                UPDATE ingest_tasks
                   SET status = 'SUCCESS', fail_code = NULL, retryable = FALSE, error_message = NULL,
                       chunk_count = ?, version = ?, updated_at = CURRENT_TIMESTAMP
                 WHERE task_id = ? AND status = 'PROCESSING'
                """, chunkCount, version, taskId);
    }

    public int updateTaskFailed(String taskId, IngestFailCode failCode, boolean retryable, String errorMessage) {
        return jdbcTemplate.update("""
                UPDATE ingest_tasks
                   SET status = 'FAILED', fail_code = ?, retryable = ?, error_message = ?,
                       chunk_count = 0, updated_at = CURRENT_TIMESTAMP
                 WHERE task_id = ? AND status = 'PROCESSING'
                """, failCode.name(), retryable, errorMessage, taskId);
    }

    /**
     * 启动恢复：把上次进程异常退出时遗留的 {@code PROCESSING} 任务统一落定为
     * {@code FAILED / TIMEOUT / retryable=TRUE}，使同一 {@code documentId+contentHash}
     * 再次登记时走 FAILED(retryable) 原地重跑（taskId/version 不变，契约 §11.4 幂等规则 2）。
     *
     * <p>幂等：只匹配 {@code PROCESSING}，SUCCESS/FAILED 等终态任务不受影响；成功写入是单事务
     * （见 {@link RagIngestWriteService}），进程崩溃时未提交事务已被 PG 回滚，不会残留半成品 doc/chunk。
     *
     * @param errorMessage 已脱敏的单行失败文案（≤500 字符，不含堆栈/URL 参数/密钥）
     * @return 本次被落定的遗留任务数（0 = 无遗留任务）
     */
    public int failStaleProcessingTasks(String errorMessage) {
        return jdbcTemplate.update("""
                UPDATE ingest_tasks
                   SET status = 'FAILED', fail_code = 'TIMEOUT', retryable = TRUE,
                       error_message = ?, updated_at = CURRENT_TIMESTAMP
                 WHERE status = 'PROCESSING'
                """, errorMessage);
    }

    // ---------------------------------------------------------------------
    // rag_documents / rag_chunks
    // ---------------------------------------------------------------------

    /** 文档是否已软删（DELETED）：契约 §11.4，此时拒绝再次入库（3001）。 */
    public boolean isDocumentDeleted(long documentId) {
        Boolean deleted = jdbcTemplate.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM rag_documents WHERE document_id = ? AND status = 'DELETED')
                """, Boolean.class, documentId);
        return Boolean.TRUE.equals(deleted);
    }

    public int maxDocumentVersion(long documentId) {
        Integer max = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(version), 0) FROM rag_documents WHERE document_id = ?",
                Integer.class, documentId);
        return max == null ? 0 : max;
    }

    /**
     * 文档级事务锁：同 documentId 的版本分配串行化（不同 hash 并发时保证 version 严格 +1）。
     * 事务结束自动释放，无需显式 unlock。
     */
    public void lockDocument(long documentId) {
        jdbcTemplate.query("SELECT pg_advisory_xact_lock(?)",
                ps -> ps.setLong(1, documentId), rs -> null);
    }

    /**
     * 查询某文档版本在 {@code rag_documents} 的状态（REQ R-5 A→B→A 回放判定）：
     * 任务为 SUCCESS 时，该 task.version 对应版本若仍 ACTIVE 才是真正幂等回放；
     * 若已 SUPERSEDED（内容被新 hash 取代后又回退）则需重新激活。
     *
     * @return 版本状态；历史异常数据缺行时返回 empty（调用方按幂等回放兜底并告警）
     */
    public Optional<RagDocumentStatus> findDocumentVersionStatus(long documentId, int version) {
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT status FROM rag_documents WHERE document_id = ? AND version = ?",
                String.class, documentId, version);
        return rows.stream().findFirst().map(RagDocumentStatus::fromDb);
    }

    /**
     * A→B→A 幂等回放：把被新版本取代（SUPERSEDED）的历史版本重新激活。
     *
     * <p>调用方必须已在同一事务内持有 {@code pg_advisory_xact_lock(document_id)}（与成功写入事务互斥），
     * 故此处“先停用其他 ACTIVE、再激活目标版本”两条 UPDATE 之间不会被并发版本写入插入，
     * 始终保证同 documentId 任一时刻至多一个 ACTIVE 版本。不新增/删除 doc、chunk（chunk 数不变），
     * 仅切换状态与 updated_at；旧版本 chunk 保留供审计，检索只查 ACTIVE。
     *
     * @return true=目标版本已由 SUPERSEDED 置为 ACTIVE；false=目标版本已不是 SUPERSEDED
     *         （持有文档锁时理论不可达，调用方按当前状态兜底处理）
     */
    public boolean reactivateDocumentVersion(long documentId, int version) {
        int supersededOthers = jdbcTemplate.update("""
                UPDATE rag_documents
                   SET status = 'SUPERSEDED', updated_at = CURRENT_TIMESTAMP
                 WHERE document_id = ? AND status = 'ACTIVE' AND version <> ?
                """, documentId, version);
        int activated = jdbcTemplate.update("""
                UPDATE rag_documents
                   SET status = 'ACTIVE', updated_at = CURRENT_TIMESTAMP
                 WHERE document_id = ? AND version = ? AND status = 'SUPERSEDED'
                """, documentId, version);
        log.info("reactivate document version documentId={} version={} supersededOthers={} activated={}",
                documentId, version, supersededOthers, activated);
        return activated == 1;
    }

    public long insertDocumentVersion(IngestTask task, int version, int chunkCount) {
        Long id = jdbcTemplate.queryForObject("""
                INSERT INTO rag_documents
                    (document_id, file_id, course_id, title, source_url, content_hash,
                     version, status, chunk_count)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)
                RETURNING id
                """, Long.class,
                task.documentId(), task.fileId(), task.courseId(), task.title(), task.sourceUrl(),
                task.contentHash(), version, chunkCount);
        if (id == null) {
            throw new IllegalStateException("insert rag_documents 未返回 id");
        }
        return id;
    }

    /** 旧 ACTIVE 版本置 SUPERSEDED（旧 chunk 保留供审计，检索只查 ACTIVE）。 */
    public int supersedeOtherActiveVersions(long documentId, long activeRagDocumentId) {
        return jdbcTemplate.update("""
                UPDATE rag_documents
                   SET status = 'SUPERSEDED', updated_at = CURRENT_TIMESTAMP
                 WHERE document_id = ? AND status = 'ACTIVE' AND id <> ?
                """, documentId, activeRagDocumentId);
    }

    /**
     * 批量写入 chunk（embedding 以 {@code ?::vector} 文本字面量写入 1024 维，无需额外扩展组件）。
     */
    public void batchInsertChunks(long ragDocumentId, long courseId, List<String> chunks,
                                  List<float[]> embeddings, String metadataJson) {
        if (chunks.isEmpty()) {
            return;
        }
        String insertSql = """
                INSERT INTO rag_chunks
                    (rag_document_id, course_id, chunk_no, content, metadata, embedding)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::vector)
                """;
        jdbcTemplate.batchUpdate(insertSql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ps.setLong(1, ragDocumentId);
                ps.setLong(2, courseId);
                ps.setInt(3, i);
                ps.setString(4, chunks.get(i));
                ps.setString(5, metadataJson);
                ps.setString(6, toVectorLiteral(embeddings.get(i)));
            }

            @Override
            public int getBatchSize() {
                return chunks.size();
            }
        });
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

    // ---------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------

    private static FileType parseFileType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return FileType.valueOf(value.trim());
    }

    private static IngestFailCode parseFailCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return IngestFailCode.valueOf(value.trim());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 新任务登记数据（请求快照，异步线程/重启后仍可执行）。
     */
    public record NewIngestTask(
            String taskId,
            long documentId,
            long courseId,
            Long fileId,
            FileType fileType,
            String sourceUrl,
            String title,
            String contentHash,
            int version,
            int chunkSize,
            int chunkOverlap,
            String traceId) {
    }
}
