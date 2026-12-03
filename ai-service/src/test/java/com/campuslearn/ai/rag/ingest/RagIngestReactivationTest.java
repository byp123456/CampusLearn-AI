package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.rag.ingest.api.dto.RagIngestAcceptedResponse;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestTaskStatusResponse;
import com.campuslearn.ai.support.RagFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 修复轮 REQ R-5 集成测试：contentHash 回退（A→B→A）的幂等回放语义。
 *
 * <p>修复前：同 {@code documentId+contentHash} 唯一索引使 A 的旧任务被永久复用，再次上报 A 时只返回
 * 旧 taskId，但 A 版本仍 SUPERSEDED、B 仍 ACTIVE → 检索命中错误内容。
 * 修复后：登记事务在文档锁内检查 task.version 对应版本状态，SUPERSEDED 时重新激活该版本
 * （当前 ACTIVE 置 SUPERSEDED、原版本置 ACTIVE），不新增 task/version/chunk、不重新执行管道。
 */
class RagIngestReactivationTest extends RagIngestIntegrationTestBase {

    private static final long COURSE_ID = 20003L;

    @Test
    @DisplayName("A→B→A：再次上报 A 返回 A 原 taskId；A 版本重新 ACTIVE、B SUPERSEDED，chunk/task 数不变且不重跑")
    void replaySupersededHashReactivatesVersion() {
        AbaScenario scenario = prepareTwoVersions(930000001L, 830000001L);

        long totalChunksBefore = countRows("SELECT COUNT(*) FROM rag_chunks");
        int embeddedBefore = embeddingModel.embeddedTextCount();
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", scenario.documentId()));

        // 再次上报 A（同 hash）：返回 A 原 taskId + SUCCESS，且不调度执行
        RagIngestAcceptedResponse replay = ragIngestService.ingest(scenario.requestA());
        assertEquals(scenario.taskIdA(), replay.taskId(), "A→B→A 回放必须返回 A 的原 taskId");
        assertEquals("SUCCESS", replay.status(), "重新激活是同步幂等回放，返回原任务 SUCCESS");

        // 不重新下载/解析/embedding、不新增 chunk/task/version
        assertEquals(embeddedBefore, embeddingModel.embeddedTextCount(), "回放重新激活不得重复 embedding");
        assertEquals(totalChunksBefore, countRows("SELECT COUNT(*) FROM rag_chunks"), "回放重新激活不得新增 chunk");
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", scenario.documentId()),
                "不得新增 task");
        assertEquals(2, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", scenario.documentId()),
                "不得新增 version");
        assertEquals(scenario.chunkCountA(), countRows(
                "SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", scenario.ragDocumentIdA()),
                "A 版本 chunk 数不变");
        assertEquals(scenario.chunkCountB(), countRows(
                "SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", scenario.ragDocumentIdB()),
                "B 版本 chunk 保留不变");

        // 版本状态切换：A ACTIVE、B SUPERSEDED，且同文档恰一个 ACTIVE
        assertEquals("ACTIVE", versionStatus(scenario.documentId(), 1), "A 版本应重新激活");
        assertEquals("SUPERSEDED", versionStatus(scenario.documentId(), 2), "B 版本应被重新取代");
        assertActiveVersion(scenario.documentId(), 1);

        // 任务仍是 SUCCESS，不含失败信息
        RagIngestTaskStatusResponse taskA = ragIngestService.getTaskStatus(scenario.taskIdA());
        assertEquals("SUCCESS", taskA.status());
        assertEquals(1, taskA.version());
        assertEquals(scenario.chunkCountA(), taskA.chunkCount());
        assertEquals("SUCCESS", ragIngestService.getTaskStatus(scenario.taskIdB()).status());
    }

    @Test
    @DisplayName("连续回放 A：A→B→A 后多次重复上报 A 仍幂等，版本/任务/chunk 状态稳定")
    void repeatedReplayOfReactivatableHashIsStable() {
        AbaScenario scenario = prepareTwoVersions(930000101L, 830000101L);
        long totalChunksBefore = countRows("SELECT COUNT(*) FROM rag_chunks");
        int embeddedBefore = embeddingModel.embeddedTextCount();
        long updatedAtBefore = taskUpdatedAt(scenario.taskIdA());

        // 第一次回放：重新激活 A；之后 A 已是 ACTIVE，应走真正幂等回放
        for (int i = 1; i <= 3; i++) {
            RagIngestAcceptedResponse replay = ragIngestService.ingest(scenario.requestA());
            assertEquals(scenario.taskIdA(), replay.taskId(), "第 " + i + " 次回放应返回同一 taskId");
            assertEquals("SUCCESS", replay.status());
            assertEquals("ACTIVE", versionStatus(scenario.documentId(), 1), "第 " + i + " 次回放后 A 应保持 ACTIVE");
            assertEquals("SUPERSEDED", versionStatus(scenario.documentId(), 2), "第 " + i + " 次回放后 B 应保持 SUPERSEDED");
            assertActiveVersion(scenario.documentId(), 1);
        }
        assertEquals(embeddedBefore, embeddingModel.embeddedTextCount(), "连续回放不得重复执行");
        assertEquals(totalChunksBefore, countRows("SELECT COUNT(*) FROM rag_chunks"), "连续回放不得新增 chunk");
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", scenario.documentId()));
        assertEquals(2, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", scenario.documentId()));
        assertEquals(updatedAtBefore, taskUpdatedAt(scenario.taskIdA()), "幂等回放不得改写任务行");
    }

    @Test
    @DisplayName("A→B→A→B：再次回到 B 也能重新激活 B，可反复切换生效版本且不新增数据")
    void replayTogglesActiveVersionBothWays() {
        AbaScenario scenario = prepareTwoVersions(930000201L, 830000201L);
        long totalChunksBefore = countRows("SELECT COUNT(*) FROM rag_chunks");
        int embeddedBefore = embeddingModel.embeddedTextCount();

        // 回到 A
        RagIngestAcceptedResponse replayA = ragIngestService.ingest(scenario.requestA());
        assertEquals(scenario.taskIdA(), replayA.taskId());
        assertActiveVersion(scenario.documentId(), 1);

        // 再次回到 B：B 版本由 SUPERSEDED 重新激活
        RagIngestAcceptedResponse replayB = ragIngestService.ingest(scenario.requestB());
        assertEquals(scenario.taskIdB(), replayB.taskId(), "A→B→A→B 应返回 B 的原 taskId");
        assertEquals("SUCCESS", replayB.status());
        assertEquals("SUCCESS", ragIngestService.getTaskStatus(scenario.taskIdB()).status());

        // 回到 A，验证可反复切换
        RagIngestAcceptedResponse backToA = ragIngestService.ingest(scenario.requestA());
        assertEquals(scenario.taskIdA(), backToA.taskId());

        assertEquals("ACTIVE", versionStatus(scenario.documentId(), 1));
        assertEquals("SUPERSEDED", versionStatus(scenario.documentId(), 2));
        assertActiveVersion(scenario.documentId(), 1);
        assertEquals(totalChunksBefore, countRows("SELECT COUNT(*) FROM rag_chunks"), "切换版本不得新增 chunk");
        assertEquals(embeddedBefore, embeddingModel.embeddedTextCount(), "切换版本不得重新执行管道");
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", scenario.documentId()));
        assertEquals(2, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", scenario.documentId()));
        assertEquals(scenario.chunkCountA(), countRows(
                "SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", scenario.ragDocumentIdA()));
        assertEquals(scenario.chunkCountB(), countRows(
                "SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", scenario.ragDocumentIdB()));
    }

    // ------------------------------------------------------------------
    // fixtures / helpers
    // ------------------------------------------------------------------

    /** A→B 两版本入库完成后的测试上下文。 */
    private record AbaScenario(
            long documentId,
            RagIngestRequest requestA,
            RagIngestRequest requestB,
            String taskIdA,
            String taskIdB,
            long ragDocumentIdA,
            long ragDocumentIdB,
            int chunkCountA,
            int chunkCountB) {
    }

    /** 入库 A 再入库 B（B 成功后 A 应为 SUPERSEDED、B ACTIVE），返回断言所需上下文。 */
    private AbaScenario prepareTwoVersions(long documentId, long fileId) {
        byte[] contentA = utf8(RagFixtures.markdown("A→B→A 回退测试 A", "[fixture:aba-a]"));
        byte[] contentB = utf8(RagFixtures.markdown("A→B→A 回退测试 B", "[fixture:aba-b]"));
        String pathA = "/kb/aba-" + documentId + "-a.md";
        String pathB = "/kb/aba-" + documentId + "-b.md";
        server.serve(pathA, contentA);
        server.serve(pathB, contentB);
        RagIngestRequest requestA = ingestRequest(documentId, fileId, COURSE_ID, "回退测试 A",
                server.url(pathA), FileType.MARKDOWN, sha256Hex(contentA), null, null,
                "trace-aba-a-" + documentId);
        RagIngestRequest requestB = ingestRequest(documentId, fileId, COURSE_ID, "回退测试 B",
                server.url(pathB), FileType.MARKDOWN, sha256Hex(contentB), null, null,
                "trace-aba-b-" + documentId);

        RagIngestTaskStatusResponse statusA = awaitTerminal(ragIngestService.ingest(requestA).taskId());
        assertEquals("SUCCESS", statusA.status(), "A 版本应入库成功");
        assertEquals(1, statusA.version());
        RagIngestTaskStatusResponse statusB = awaitTerminal(ragIngestService.ingest(requestB).taskId());
        assertEquals("SUCCESS", statusB.status(), "B 版本应入库成功");
        assertEquals(2, statusB.version(), "hash 变化应分配 version=2");

        // 初始状态：A(version=1) SUPERSEDED、B(version=2) ACTIVE
        assertEquals("SUPERSEDED", versionStatus(documentId, 1));
        assertEquals("ACTIVE", versionStatus(documentId, 2));
        assertActiveVersion(documentId, 2);

        Long ragDocumentIdA = jdbcTemplate.queryForObject(
                "SELECT id FROM rag_documents WHERE document_id = ? AND version = 1", Long.class, documentId);
        Long ragDocumentIdB = jdbcTemplate.queryForObject(
                "SELECT id FROM rag_documents WHERE document_id = ? AND version = 2", Long.class, documentId);
        assertNotNull(ragDocumentIdA);
        assertNotNull(ragDocumentIdB);
        assertTrue(statusA.chunkCount() > 0 && statusB.chunkCount() > 0, "两版本均应有 chunk");
        return new AbaScenario(documentId, requestA, requestB, statusA.taskId(), statusB.taskId(),
                ragDocumentIdA, ragDocumentIdB, statusA.chunkCount(), statusB.chunkCount());
    }

    private String versionStatus(long documentId, int version) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM rag_documents WHERE document_id = ? AND version = ?",
                String.class, documentId, version);
    }

    /** 断言同文档恰一个 ACTIVE 版本且为期望版本。 */
    private void assertActiveVersion(long documentId, int expectedVersion) {
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'", documentId),
                "同 documentId 任一时刻只能有一个 ACTIVE 版本");
        Integer activeVersion = jdbcTemplate.queryForObject(
                "SELECT version FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'",
                Integer.class, documentId);
        assertEquals(expectedVersion, activeVersion, "生效版本号不符");
    }

    /** 任务行 updated_at（millis），用于断言幂等回放不写任务行。 */
    private long taskUpdatedAt(String taskId) {
        java.sql.Timestamp updatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM ingest_tasks WHERE task_id = ?", java.sql.Timestamp.class, taskId);
        assertNotNull(updatedAt);
        return updatedAt.getTime();
    }
}
