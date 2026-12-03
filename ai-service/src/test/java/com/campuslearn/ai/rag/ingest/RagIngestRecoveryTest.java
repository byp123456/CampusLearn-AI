package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.rag.ingest.api.dto.RagIngestAcceptedResponse;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestTaskStatusResponse;
import com.campuslearn.ai.support.RagFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 修复轮 REQ R-3 集成测试：服务重启后遗留 PROCESSING 任务的启动恢复。
 *
 * <p>修复前：进程重启后未完成任务永久停在 PROCESSING（无恢复/无超时），查询接口永远返回 PROCESSING。
 * 修复后：启动时把残留 PROCESSING 统一落定为 FAILED/TIMEOUT/retryable=true 并写脱敏文案；
 * 同一 {@code documentId+contentHash} 再次登记会走 FAILED(retryable) 原地重跑（taskId/version 不变）。
 */
class RagIngestRecoveryTest extends RagIngestIntegrationTestBase {

    /** 与 {@link RagIngestRecovery#RESTART_INTERRUPTED_MESSAGE} 对齐的契约文案（DB 中必须逐字一致）。 */
    private static final String RESTART_INTERRUPTED_MESSAGE = "服务重启中断，可重试（可能已部分执行）";
    private static final long COURSE_ID = 20004L;
    private static final String STALE_TASK_ID = "rag-" + "1".repeat(32);

    @Autowired
    private RagIngestRecovery ragIngestRecovery;

    @Test
    @DisplayName("启动恢复：遗留 PROCESSING → FAILED/TIMEOUT/retryable=true（脱敏文案）；同 hash 登记原地重跑成功")
    void staleProcessingTaskRecoveredAndRerunsOnSameHash() {
        long documentId = 940000001L;
        long fileId = 840000001L;
        byte[] markdown = utf8(RagFixtures.markdown("重启恢复", "[fixture:recovery]"));
        server.serve("/kb/recovery.md", markdown);
        String contentHash = sha256Hex(markdown);
        insertProcessingTask(STALE_TASK_ID, documentId, fileId, "重启恢复文档",
                server.url("/kb/recovery.md"), contentHash);

        // 模拟重启：启动恢复把遗留 PROCESSING 落定为可重试失败
        assertEquals(1, ragIngestRecovery.recoverStaleProcessingTasks(), "应恢复 1 个遗留 PROCESSING 任务");

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT status, fail_code, retryable, error_message, chunk_count FROM ingest_tasks WHERE task_id = ?",
                STALE_TASK_ID);
        assertEquals("FAILED", row.get("status"));
        assertEquals("TIMEOUT", row.get("fail_code"));
        assertEquals(Boolean.TRUE, row.get("retryable"), "重启中断必须可重试");
        assertEquals(RESTART_INTERRUPTED_MESSAGE, row.get("error_message"), "错误文案必须脱敏且固定");
        assertEquals(0, row.get("chunk_count"));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId),
                "恢复不得产生半成品文档");
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_chunks"));

        // 同 hash 再次登记：走 FAILED(retryable) 原地重跑（taskId/version 不变，不新增任务）
        RagIngestRequest request = ingestRequest(documentId, fileId, COURSE_ID, "重启恢复文档",
                server.url("/kb/recovery.md"), FileType.MARKDOWN, contentHash, null, null,
                "trace-recovery-0001");
        RagIngestAcceptedResponse accepted = ragIngestService.ingest(request);
        assertEquals(STALE_TASK_ID, accepted.taskId(), "可重试失败原地重跑必须复用原 taskId");
        assertEquals("PROCESSING", accepted.status(), "重跑登记应重新调度执行");

        RagIngestTaskStatusResponse success = awaitTerminal(accepted.taskId());
        assertEquals("SUCCESS", success.status());
        assertEquals(1, success.version(), "原地重跑 version 不变");
        assertTrue(success.chunkCount() > 0);
        assertEquals(1, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId),
                "不得新增任务行");
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'", documentId));
        assertEquals(success.chunkCount(), countRows("SELECT COUNT(*) FROM rag_chunks"));

        // 恢复幂等：任务已 SUCCESS，再次恢复不产生任何变更
        assertEquals(0, ragIngestRecovery.recoverStaleProcessingTasks(), "无 PROCESSING 任务时恢复应为 no-op");
        assertEquals("SUCCESS", ragIngestService.getTaskStatus(STALE_TASK_ID).status());
    }

    @Test
    @DisplayName("启动恢复幂等且只影响 PROCESSING：SUCCESS/FAILED 终态任务状态与文案不变")
    void recoveryOnlyAffectsProcessingTasks() {
        long documentId = 940000101L;
        insertTaskWithStatus("rag-" + "2".repeat(32), documentId, 840000101L, "SUCCESS", null, false, null);
        insertTaskWithStatus("rag-" + "3".repeat(32), documentId, 840000102L, "FAILED", "PARSE_FAILED", false,
                "源文件无法解析");
        insertTaskWithStatus("rag-" + "4".repeat(32), documentId, 840000103L, "FAILED", "TIMEOUT", true,
                "上次下载超时，可重试");

        assertEquals(0, ragIngestRecovery.recoverStaleProcessingTasks(), "无遗留 PROCESSING 任务时不应更新任何行");
        assertEquals(0, ragIngestRecovery.recoverStaleProcessingTasks(), "重复恢复必须幂等");

        Map<String, Object> successRow = taskRow("rag-" + "2".repeat(32));
        assertEquals("SUCCESS", successRow.get("status"));
        assertNull(successRow.get("fail_code"));
        assertFalse((Boolean) successRow.get("retryable"));

        Map<String, Object> parseFailedRow = taskRow("rag-" + "3".repeat(32));
        assertEquals("FAILED", parseFailedRow.get("status"));
        assertEquals("PARSE_FAILED", parseFailedRow.get("fail_code"), "恢复不得改写既有失败码");
        assertFalse((Boolean) parseFailedRow.get("retryable"));

        Map<String, Object> timeoutFailedRow = taskRow("rag-" + "4".repeat(32));
        assertEquals("TIMEOUT", timeoutFailedRow.get("fail_code"));
        assertEquals("上次下载超时，可重试", timeoutFailedRow.get("error_message"), "恢复不得改写既有失败文案");
    }

    // ------------------------------------------------------------------
    // fixtures / helpers
    // ------------------------------------------------------------------

    /** 直接 SQL 插入一条遗留 PROCESSING 任务（模拟进程重启时的库内状态）。 */
    private void insertProcessingTask(String taskId, long documentId, long fileId, String title,
                                      String sourceUrl, String contentHash) {
        jdbcTemplate.update("""
                INSERT INTO ingest_tasks
                    (task_id, document_id, course_id, file_id, file_type, source_url, title, content_hash,
                     status, chunk_count, retryable, version, chunk_size, chunk_overlap, trace_id)
                VALUES (?, ?, ?, ?, 'MARKDOWN', ?, ?, ?, 'PROCESSING', 0, FALSE, 1, 800, 100, ?)
                """, taskId, documentId, COURSE_ID, fileId, sourceUrl, title, contentHash,
                "trace-stale-" + taskId);
    }

    /** 直接 SQL 插入终态任务（用于验证恢复只匹配 PROCESSING）。 */
    private void insertTaskWithStatus(String taskId, long documentId, long fileId, String status,
                                      String failCode, boolean retryable, String errorMessage) {
        String contentHash = "e".repeat(63) + taskId.charAt(taskId.length() - 1);
        jdbcTemplate.update("""
                INSERT INTO ingest_tasks
                    (task_id, document_id, course_id, file_id, file_type, source_url, title, content_hash,
                     status, fail_code, chunk_count, retryable, version, chunk_size, chunk_overlap, trace_id,
                     error_message)
                VALUES (?, ?, ?, ?, 'MARKDOWN', 'https://example.com/fixture.md', '终态任务', ?, ?, ?, 2, ?, 1,
                        800, 100, ?, ?)
                """, taskId, documentId, COURSE_ID, fileId, contentHash, status, failCode, retryable,
                "trace-terminal-" + taskId, errorMessage);
    }

    private Map<String, Object> taskRow(String taskId) {
        return jdbcTemplate.queryForMap(
                "SELECT status, fail_code, retryable, error_message FROM ingest_tasks WHERE task_id = ?", taskId);
    }
}
