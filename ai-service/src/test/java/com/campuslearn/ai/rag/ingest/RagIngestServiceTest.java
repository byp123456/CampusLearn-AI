package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.rag.ingest.api.dto.ChunkStrategyRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestAcceptedResponse;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestTaskStatusResponse;
import com.campuslearn.ai.support.RagFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 入库服务集成测试（真实 PG test 库 + 本地 HttpServer fixture + 确定性 Fake EmbeddingModel）。
 *
 * <p>覆盖验收 AC-M2-03：同 hash 严格幂等、hash 变化版本化（旧版 SUPERSEDED/旧 chunk 保留）、
 * 失败码/retryable、失败不产生 half 数据、同 hash 并发唯一索引收敛、DELETED 文档 3001、
 * 切分策略缺省/边界校验。
 */
class RagIngestServiceTest extends RagIngestIntegrationTestBase {

    private static final long COURSE_ID = 20002L;

    @Test
    @DisplayName("AC-M2-03 幂等：同 documentId+contentHash 重复调用返回原 taskId，不重复执行/不重复 chunk")
    void sameHashReturnsSameTaskIdWithoutReexecution() {
        long documentId = 920000001L;
        byte[] markdown = utf8(RagFixtures.markdown("MySQL 索引", "[fixture:idempotent]"));
        server.serve("/kb/mysql.md", markdown);
        String hash = sha256Hex(markdown);
        RagIngestRequest request = ingestRequest(documentId, 820000001L, COURSE_ID, "MySQL 索引知识库",
                server.url("/kb/mysql.md"), FileType.MARKDOWN, hash, null, null, "trace-idem-0001");

        RagIngestAcceptedResponse first = ragIngestService.ingest(request);
        assertEquals("PROCESSING", first.status());

        RagIngestTaskStatusResponse firstStatus = awaitTerminal(first.taskId());
        assertEquals("SUCCESS", firstStatus.status());
        assertEquals(1, firstStatus.version());
        assertTrue(firstStatus.chunkCount() > 0, "成功任务应有 chunk");
        int chunksAfterFirst = firstStatus.chunkCount();
        int embeddedAfterFirst = embeddingModel.embeddedTextCount();
        assertEquals(chunksAfterFirst, embeddedAfterFirst, "每个 chunk 应恰好一次 embedding");

        RagIngestAcceptedResponse second = ragIngestService.ingest(request);
        assertEquals(first.taskId(), second.taskId(), "同 hash 重复调用必须返回原 taskId");
        assertEquals("SUCCESS", second.status(), "幂等重放返回原任务当前状态");
        assertEquals(embeddedAfterFirst, embeddingModel.embeddedTextCount(), "幂等重放不得重复执行 embedding");
        assertEquals(chunksAfterFirst, countRows("SELECT COUNT(*) FROM rag_chunks WHERE course_id = ?", COURSE_ID));
        assertEquals(1, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId));
        assertEquals(1, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'", documentId));
    }

    @Test
    @DisplayName("AC-M2-03 版本化：hash 变化 → 新任务/version+1、旧版 SUPERSEDED、旧 chunk 保留、新版 ACTIVE")
    void hashChangeCreatesNewVersionAndSupersedesOld() {
        long documentId = 920000101L;
        long fileId = 820000101L;
        byte[] versionA = utf8(RagFixtures.markdown("Redis 缓存", "[fixture:version-a]"));
        byte[] versionB = utf8(RagFixtures.markdown("Redis 缓存进阶", "[fixture:version-b]"));
        server.serve("/kb/redis-v1.md", versionA);
        server.serve("/kb/redis-v2.md", versionB);

        RagIngestAcceptedResponse first = ragIngestService.ingest(ingestRequest(documentId, fileId, COURSE_ID,
                "Redis 缓存知识库", server.url("/kb/redis-v1.md"), FileType.MARKDOWN,
                sha256Hex(versionA), null, null, "trace-version-0001"));
        RagIngestTaskStatusResponse firstStatus = awaitTerminal(first.taskId());
        assertEquals("SUCCESS", firstStatus.status());
        assertEquals(1, firstStatus.version());
        int v1ChunkCount = firstStatus.chunkCount();
        assertTrue(v1ChunkCount > 0);
        Long v1RagDocumentId = jdbcTemplate.queryForObject(
                "SELECT id FROM rag_documents WHERE document_id = ? AND version = 1", Long.class, documentId);
        assertNotNull(v1RagDocumentId);

        RagIngestAcceptedResponse second = ragIngestService.ingest(ingestRequest(documentId, fileId, COURSE_ID,
                "Redis 缓存知识库", server.url("/kb/redis-v2.md"), FileType.MARKDOWN,
                sha256Hex(versionB), null, null, "trace-version-0002"));
        assertNotEquals(first.taskId(), second.taskId(), "hash 变化必须创建新任务");

        RagIngestTaskStatusResponse secondStatus = awaitTerminal(second.taskId());
        assertEquals("SUCCESS", secondStatus.status());
        assertEquals(2, secondStatus.version(), "hash 变化 → version = 旧 max(version)+1");
        assertTrue(secondStatus.chunkCount() > 0);

        List<Map<String, Object>> versions = jdbcTemplate.queryForList(
                "SELECT version, status, chunk_count FROM rag_documents WHERE document_id = ? ORDER BY version",
                documentId);
        assertEquals(2, versions.size(), "应有 2 个文档版本，实际=" + versions);
        assertEquals("SUPERSEDED", versions.get(0).get("status"));
        assertEquals("ACTIVE", versions.get(1).get("status"));
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'", documentId),
                "同一文档只能有一个 ACTIVE 版本");
        assertEquals(v1ChunkCount, countRows(
                "SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", v1RagDocumentId),
                "旧版本 chunk 必须保留（供审计）");
        Long v2RagDocumentId = jdbcTemplate.queryForObject(
                "SELECT id FROM rag_documents WHERE document_id = ? AND version = 2", Long.class, documentId);
        assertEquals(secondStatus.chunkCount(), countRows(
                "SELECT COUNT(*) FROM rag_chunks WHERE rag_document_id = ?", v2RagDocumentId));
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));

        RagIngestTaskStatusResponse queried = ragIngestService.getTaskStatus(second.taskId());
        assertEquals(2, queried.version());
        assertEquals(secondStatus.chunkCount(), queried.chunkCount());
    }

    @Test
    @DisplayName("失败：坏 PDF → FAILED/PARSE_FAILED/不可重试，且不产生 half doc/chunk")
    void corruptPdfFailsWithoutHalfWrite() {
        long documentId = 920000201L;
        byte[] badPdf = utf8("this is not a valid pdf document");
        server.serve("/kb/bad.pdf", badPdf);
        RagIngestRequest request = ingestRequest(documentId, 820000201L, COURSE_ID, "坏 PDF",
                server.url("/kb/bad.pdf"), FileType.PDF, sha256Hex(badPdf), null, null, "trace-fail-pdf-0001");

        RagIngestAcceptedResponse accepted = ragIngestService.ingest(request);
        RagIngestTaskStatusResponse status = awaitTerminal(accepted.taskId());

        assertEquals("FAILED", status.status());
        assertEquals("PARSE_FAILED", status.failCode());
        assertFalse(status.retryable(), "坏文件不可重试");
        assertEquals(0, status.chunkCount());
        assertEquals(1, status.version());
        assertNotNull(status.updatedAt());
        Map<String, Object> taskRow = jdbcTemplate.queryForMap(
                "SELECT status, fail_code, retryable, error_message FROM ingest_tasks WHERE task_id = ?",
                accepted.taskId());
        assertEquals("FAILED", taskRow.get("status"));
        assertEquals("PARSE_FAILED", taskRow.get("fail_code"));
        assertEquals(Boolean.FALSE, taskRow.get("retryable"));
        assertNotNull(taskRow.get("error_message"), "失败原因应落库（脱敏短文案）");
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_chunks"));
    }

    @Test
    @DisplayName("失败：源文件 404 → FAILED/STORAGE_FAILED/不可重试，且不产生 half doc/chunk")
    void download404FailsWithoutHalfWrite() {
        long documentId = 920000301L;
        RagIngestRequest request = ingestRequest(documentId, 820000301L, COURSE_ID, "缺失文档",
                server.url("/kb/not-found.txt"), FileType.TXT, "d".repeat(64), null, null,
                "trace-fail-404-0001");

        RagIngestAcceptedResponse accepted = ragIngestService.ingest(request);
        RagIngestTaskStatusResponse status = awaitTerminal(accepted.taskId());

        assertEquals("FAILED", status.status());
        assertEquals("STORAGE_FAILED", status.failCode());
        assertFalse(status.retryable(), "404 不可重试");
        assertEquals(0, status.chunkCount());
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_chunks"));
    }

    @Test
    @DisplayName("失败：embedding 失败重试 2 次 → EMBEDDING_FAILED/可重试；随后原地重跑成功且 taskId/version 不变")
    void embeddingFailureRetriesThenRerunsInPlace() {
        long documentId = 920000401L;
        byte[] text = utf8(RagFixtures.plainText("Embedding 重试测试", "FAIL_EMBED"));
        server.serve("/kb/fail-embed.txt", text);
        RagIngestRequest request = ingestRequest(documentId, 820000401L, COURSE_ID, "Embedding 失败文档",
                server.url("/kb/fail-embed.txt"), FileType.TXT, sha256Hex(text), null, null,
                "trace-fail-embed-0001");

        embeddingModel.failWhenTextContains("FAIL_EMBED");
        RagIngestAcceptedResponse first = ragIngestService.ingest(request);
        RagIngestTaskStatusResponse failed = awaitTerminal(first.taskId());

        assertEquals("FAILED", failed.status());
        assertEquals("EMBEDDING_FAILED", failed.failCode());
        assertTrue(failed.retryable(), "embedding 失败可重试");
        assertEquals(ChunkEmbeddingServiceTestConstants.MAX_ATTEMPTS, embeddingModel.callCount(),
                "embedding 应首次 + 重试 2 次 = 3 次调用");
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId));
        assertEquals(0, countRows("SELECT COUNT(*) FROM rag_chunks"));

        // 排除故障后同请求幂等重放：FAILED(retryable) 原地重跑，taskId/version 不变
        embeddingModel.failWhenTextContains(null);
        embeddingModel.resetCounters();
        RagIngestAcceptedResponse retry = ragIngestService.ingest(request);
        assertEquals(first.taskId(), retry.taskId(), "FAILED retryable 原地重跑必须复用原 taskId");

        RagIngestTaskStatusResponse success = awaitTerminal(retry.taskId());
        assertEquals("SUCCESS", success.status());
        assertEquals(1, success.version(), "原地重跑 version 不变");
        assertTrue(success.chunkCount() > 0);
        assertNull(success.failCode());
        assertFalse(success.retryable());
        assertEquals(1, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));
        assertEquals(1, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId));
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'", documentId));
    }

    @Test
    @DisplayName("并发安全：同 hash 并发登记由唯一索引收敛到同一 taskId，只执行一次")
    void concurrentSameHashConvergesToSingleTask() throws Exception {
        long documentId = 920000501L;
        byte[] markdown = utf8(RagFixtures.markdown("并发安全", "[fixture:concurrent]"));
        server.serve("/kb/concurrent.md", markdown);
        RagIngestRequest request = ingestRequest(documentId, 820000501L, COURSE_ID, "并发入库文档",
                server.url("/kb/concurrent.md"), FileType.MARKDOWN, sha256Hex(markdown), null, null,
                "trace-concurrent-0001");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        try {
            Future<RagIngestAcceptedResponse> first = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return ragIngestService.ingest(request);
            });
            Future<RagIngestAcceptedResponse> second = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return ragIngestService.ingest(request);
            });
            startGate.countDown();
            RagIngestAcceptedResponse firstResult = first.get(15, TimeUnit.SECONDS);
            RagIngestAcceptedResponse secondResult = second.get(15, TimeUnit.SECONDS);
            assertEquals(firstResult.taskId(), secondResult.taskId(),
                    "同 hash 并发登记必须由唯一索引收敛到同一任务");
        } finally {
            pool.shutdownNow();
        }

        RagIngestAcceptedResponse accepted = ragIngestService.ingest(request);
        RagIngestTaskStatusResponse status = awaitTerminal(accepted.taskId());
        assertEquals("SUCCESS", status.status());
        assertEquals(1, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId),
                "同一 hash 只能有一个任务行");
        assertEquals(1, countRows("SELECT COUNT(*) FROM rag_documents WHERE document_id = ?", documentId));
        assertEquals(status.chunkCount(), countRows("SELECT COUNT(*) FROM rag_chunks"));
        assertEquals(status.chunkCount(), embeddingModel.embeddedTextCount(), "任务只执行一次（每 chunk 一次 embedding）");
    }

    @Test
    @DisplayName("文档已 DELETED → 3001，不登记任务（契约 §11.4 错误语义）")
    void deletedDocumentRejected() {
        long documentId = 920000601L;
        jdbcTemplate.update("""
                INSERT INTO rag_documents
                    (document_id, file_id, course_id, title, source_url, content_hash, version, status, chunk_count)
                VALUES (?, ?, ?, '已删除文档', 'https://example.com/deleted.md', ?, 1, 'DELETED', 0)
                """, documentId, 820000601L, COURSE_ID, "e".repeat(64));
        byte[] text = utf8(RagFixtures.plainText("DELETED", ""));
        RagIngestRequest request = ingestRequest(documentId, 820000601L, COURSE_ID, "已删除文档",
                server.url("/kb/deleted.txt"), FileType.TXT, sha256Hex(text), null, null,
                "trace-deleted-0001");

        assertBizError(() -> ragIngestService.ingest(request), ErrorCode.RESOURCE_NOT_FOUND);
        assertEquals(0, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));
    }

    @Test
    @DisplayName("并发不同 hash：advisory lock 串行化版本分配，两任务均成功、版本唯一且仅一个 ACTIVE")
    void concurrentDifferentHashesAllocateDistinctVersions() throws Exception {
        long documentId = 920000701L;
        byte[] contentA = utf8(RagFixtures.markdown("并发版本 A", "[fixture:concurrent-a]"));
        byte[] contentB = utf8(RagFixtures.markdown("并发版本 B", "[fixture:concurrent-b]"));
        server.serve("/kb/conc-a.md", contentA);
        server.serve("/kb/conc-b.md", contentB);
        RagIngestRequest requestA = ingestRequest(documentId, 820000701L, COURSE_ID, "并发版本 A",
                server.url("/kb/conc-a.md"), FileType.MARKDOWN, sha256Hex(contentA), null, null,
                "trace-concurrent-a");
        RagIngestRequest requestB = ingestRequest(documentId, 820000702L, COURSE_ID, "并发版本 B",
                server.url("/kb/conc-b.md"), FileType.MARKDOWN, sha256Hex(contentB), null, null,
                "trace-concurrent-b");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        RagIngestAcceptedResponse resultA;
        RagIngestAcceptedResponse resultB;
        try {
            Future<RagIngestAcceptedResponse> futureA = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return ragIngestService.ingest(requestA);
            });
            Future<RagIngestAcceptedResponse> futureB = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return ragIngestService.ingest(requestB);
            });
            startGate.countDown();
            resultA = futureA.get(15, TimeUnit.SECONDS);
            resultB = futureB.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertNotEquals(resultA.taskId(), resultB.taskId(), "不同 hash 必须是不同任务");

        RagIngestTaskStatusResponse statusA = awaitTerminal(resultA.taskId());
        RagIngestTaskStatusResponse statusB = awaitTerminal(resultB.taskId());
        assertEquals("SUCCESS", statusA.status(), "版本 A 任务应成功: " + statusA);
        assertEquals("SUCCESS", statusB.status(), "版本 B 任务应成功: " + statusB);

        List<Integer> versions = jdbcTemplate.queryForList(
                "SELECT version FROM rag_documents WHERE document_id = ? ORDER BY version",
                Integer.class, documentId);
        assertEquals(List.of(1, 2), versions, "并发不同 hash 应分配唯一递增版本");
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'ACTIVE'", documentId),
                "并发写入后仍只能有一个 ACTIVE 版本");
        assertEquals(1, countRows(
                "SELECT COUNT(*) FROM rag_documents WHERE document_id = ? AND status = 'SUPERSEDED'", documentId));
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ?", documentId));
        assertEquals(2, countRows("SELECT COUNT(*) FROM ingest_tasks WHERE document_id = ? AND status = 'SUCCESS'",
                documentId));
    }

    @Test
    @DisplayName("切分策略：缺省回退 800/100；显式值生效；越界/overlap>=size → 1001")
    void chunkStrategyResolution() {
        RagIngestService.ChunkStrategy defaults = ragIngestService.resolveChunkStrategy(null);
        assertEquals(800, defaults.size(), "默认 size 应绑定 app.ai.chunk.size=800");
        assertEquals(100, defaults.overlap(), "默认 overlap 应绑定 app.ai.chunk.overlap=100");

        RagIngestService.ChunkStrategy explicit = ragIngestService.resolveChunkStrategy(
                new ChunkStrategyRequest(500, 50));
        assertEquals(500, explicit.size());
        assertEquals(50, explicit.overlap());

        RagIngestService.ChunkStrategy partial = ragIngestService.resolveChunkStrategy(
                new ChunkStrategyRequest(null, null));
        assertEquals(800, partial.size());
        assertEquals(100, partial.overlap());

        assertBizError(() -> ragIngestService.resolveChunkStrategy(new ChunkStrategyRequest(200, 200)),
                ErrorCode.PARAM_INVALID);
        assertBizError(() -> ragIngestService.resolveChunkStrategy(new ChunkStrategyRequest(50, 10)),
                ErrorCode.PARAM_INVALID);
        assertBizError(() -> ragIngestService.resolveChunkStrategy(new ChunkStrategyRequest(800, 600)),
                ErrorCode.PARAM_INVALID);
    }

    /** 与 ChunkEmbeddingService.MAX_ATTEMPTS 对齐（避免测试依赖实现细节硬编码）。 */
    private static final class ChunkEmbeddingServiceTestConstants {
        private static final int MAX_ATTEMPTS = com.campuslearn.ai.rag.ingest.embed.ChunkEmbeddingService.MAX_ATTEMPTS;

        private ChunkEmbeddingServiceTestConstants() {
        }
    }
}
