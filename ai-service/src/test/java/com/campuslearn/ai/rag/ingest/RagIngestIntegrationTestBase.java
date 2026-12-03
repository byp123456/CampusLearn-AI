package com.campuslearn.ai.rag.ingest;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestTaskStatusResponse;
import com.campuslearn.ai.support.FakeEmbeddingTestConfig;
import com.campuslearn.ai.support.LocalHttpFileServer;
import com.campuslearn.ai.support.TestEmbeddingModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * T2.4 入库集成测试基类：真实 PG test 库（Flyway V1+V2）+ 真实 Redis（签名 nonce，由 MockMvc 用例覆盖）
 * + 本地 JDK HttpServer fixture + 确定性 Fake EmbeddingModel（禁止外网）。
 *
 * <p>每用例前清理 {@code rag_chunks/rag_documents/ingest_tasks}（真实 PG 表），保证幂等/版本断言独立；
 * 异步任务统一轮询到终态，避免测试间残留 PROCESSING 任务。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(FakeEmbeddingTestConfig.class)
abstract class RagIngestIntegrationTestBase {

    private static final Duration TERMINAL_TIMEOUT = Duration.ofSeconds(20);
    private static final long POLL_INTERVAL_MILLIS = 25L;

    protected static LocalHttpFileServer server;

    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected RagIngestService ragIngestService;
    @Autowired
    protected RagIngestRepository ragIngestRepository;
    @Autowired
    protected TestEmbeddingModel embeddingModel;
    @Autowired
    protected ObjectMapper objectMapper;

    @BeforeAll
    static void startFixtureServer() {
        server = LocalHttpFileServer.start();
    }

    @AfterAll
    static void stopFixtureServer() {
        if (server != null) {
            server.close();
        }
    }

    @BeforeEach
    void cleanRagTablesAndFakeState() {
        cleanRagTables();
        embeddingModel.failAlways(false);
        embeddingModel.failWhenTextContains(null);
        embeddingModel.resetCounters();
    }

    @AfterEach
    void cleanRagTablesAfterTest() {
        cleanRagTables();
        embeddingModel.resetCounters();
    }

    /** 真实 PG test 库清理：测试前后各执行一次，避免幂等/版本断言被历史数据污染。 */
    private void cleanRagTables() {
        server.reset();
        jdbcTemplate.update("DELETE FROM rag_chunks");
        jdbcTemplate.update("DELETE FROM rag_documents");
        jdbcTemplate.update("DELETE FROM ingest_tasks");
    }

    protected RagIngestTaskStatusResponse awaitTerminal(String taskId) {
        RagIngestTaskStatusResponse status = ragIngestService.getTaskStatus(taskId);
        long deadline = System.nanoTime() + TERMINAL_TIMEOUT.toNanos();
        while ("PROCESSING".equals(status.status()) && System.nanoTime() < deadline) {
            sleepQuietly(POLL_INTERVAL_MILLIS);
            status = ragIngestService.getTaskStatus(taskId);
        }
        if ("PROCESSING".equals(status.status())) {
            fail("任务在 " + TERMINAL_TIMEOUT.toSeconds() + "s 内未到终态: " + taskId);
        }
        return status;
    }

    protected long countRows(String sql, Object... args) {
        Long count = jdbcTemplate.queryForObject(sql, Long.class, args);
        assertNotNull(count);
        return count;
    }

    protected static RagIngestRequest ingestRequest(long documentId, long fileId, long courseId, String title,
                                                    String sourceUrl, FileType fileType, String contentHash,
                                                    Integer chunkSize, Integer chunkOverlap, String traceId) {
        return new RagIngestRequest(documentId, fileId, courseId, title, sourceUrl, contentHash,
                fileType,
                chunkSize == null && chunkOverlap == null ? null : new com.campuslearn.ai.rag.ingest.api.dto.ChunkStrategyRequest(
                        chunkSize, chunkOverlap),
                traceId);
    }

    protected static String sha256Hex(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(Character.forDigit((value >> 4) & 0x0F, 16));
                hex.append(Character.forDigit(value & 0x0F, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("sha256 计算失败", e);
        }
    }

    protected static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    protected static void assertBizError(ErrorCodeSupplier action, com.campuslearn.ai.common.error.ErrorCode expected) {
        try {
            action.run();
            fail("应抛出 BizException(" + expected.code() + ")");
        } catch (BizException e) {
            assertEquals(expected.code(), e.errorCode().code(),
                    "错误码不符，实际=" + e.errorCode().code() + " message=" + e.getMessage());
        }
    }

    protected static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("测试等待被中断");
        }
    }

    @FunctionalInterface
    protected interface ErrorCodeSupplier {
        void run();
    }
}
