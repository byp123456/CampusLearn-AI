package com.campuslearn.ai.rag.ingest.download;

import com.campuslearn.ai.config.RagIngestProperties;
import com.campuslearn.ai.rag.ingest.IngestFailCode;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import com.campuslearn.ai.support.LocalHttpFileServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 下载器/SSRF 防护单测（本地 JDK HttpServer，不依赖外网）。
 *
 * <p>覆盖：默认阻断回环/私网、Scheme 白名单、禁止重定向、404/5xx 失败码、超时、大小上限；
 * test profile 打开 allow-private-addresses 仅为本地 fixture，生产默认值另有断言。
 */
class SourceDocumentDownloaderTest {

    private static LocalHttpFileServer server;

    @BeforeAll
    static void startServer() {
        server = LocalHttpFileServer.start();
    }

    @AfterAll
    static void stopServer() {
        server.close();
    }

    @Test
    @DisplayName("默认配置（allow-private-addresses=false）阻断回环地址：SSRF 基础防护")
    void blocksLoopbackByDefault() {
        server.serve("/ssrf/doc.txt", "secret");
        SourceDocumentDownloader downloader = downloader(properties(false, 1024 * 1024, 3000));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(server.url("/ssrf/doc.txt")));

        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertFalse(exception.retryable(), "SSRF 拒绝不应标记可重试");
    }

    @Test
    @DisplayName("默认配置阻断 localhost 主机名（解析为回环地址同样拒绝）")
    void blocksLocalhostHostname() {
        server.serve("/ssrf/host.txt", "secret");
        SourceDocumentDownloader downloader = downloader(properties(false, 1024 * 1024, 3000));
        String url = "http://localhost:" + server.port() + "/ssrf/host.txt";

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(url));
        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertFalse(exception.retryable());
    }

    @Test
    @DisplayName("禁止 file:// 等非 http(s) 协议")
    void blocksFileScheme() {
        SourceDocumentDownloader downloader = downloader(properties(true, 1024 * 1024, 3000));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download("file:///C:/Windows/win.ini"));
        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertFalse(exception.retryable());
    }

    @Test
    @DisplayName("测试放行私网（allow-private-addresses=true）时可下载本地 fixture")
    void downloadsLocalFixtureWhenPrivateAddressesAllowed() throws IOException {
        byte[] content = "CampusLearn RAG download fixture".getBytes(StandardCharsets.UTF_8);
        server.serve("/download/ok.txt", content);
        SourceDocumentDownloader downloader = downloader(properties(true, 1024 * 1024, 3000));

        DownloadedDocument downloaded = downloader.download(server.url("/download/ok.txt"));

        assertArrayEquals(content, downloaded.content());
    }

    @Test
    @DisplayName("HTTP 404 → STORAGE_FAILED 不可重试（资源不存在，重试无意义）")
    void http404MapsToStorageFailedNotRetryable() {
        SourceDocumentDownloader downloader = downloader(properties(true, 1024 * 1024, 3000));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(server.url("/download/missing.txt")));

        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertFalse(exception.retryable());
        assertTrue(exception.getMessage().contains("404"), "message 应包含 HTTP 状态，实际=" + exception.getMessage());
    }

    @Test
    @DisplayName("HTTP 5xx → STORAGE_FAILED 可重试（存储/网络瞬态）")
    void http500MapsToStorageFailedRetryable() {
        server.serve("/download/boom.txt", 500, "server error".getBytes(StandardCharsets.UTF_8));
        SourceDocumentDownloader downloader = downloader(properties(true, 1024 * 1024, 3000));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(server.url("/download/boom.txt")));
        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertTrue(exception.retryable());
    }

    @Test
    @DisplayName("超过 max-file-bytes 上限 → STORAGE_FAILED 不可重试（Content-Length 预检）")
    void oversizedFileRejected() {
        server.serve("/download/big.txt", "x".repeat(2048).getBytes(StandardCharsets.UTF_8));
        SourceDocumentDownloader downloader = downloader(properties(true, 100, 3000));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(server.url("/download/big.txt")));
        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertFalse(exception.retryable());
        assertTrue(exception.getMessage().contains("大小上限"), "实际=" + exception.getMessage());
    }

    @Test
    @DisplayName("读取超时 → TIMEOUT 可重试")
    void readTimeoutMapsToTimeoutRetryable() {
        server.serveDelayed("/download/slow.txt", "slow".getBytes(StandardCharsets.UTF_8), 1200);
        SourceDocumentDownloader downloader = downloader(properties(true, 1024 * 1024, 100));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(server.url("/download/slow.txt")));
        assertEquals(IngestFailCode.TIMEOUT, exception.failCode());
        assertTrue(exception.retryable());
    }

    @Test
    @DisplayName("禁止跟随重定向：302 原样失败，防止跳转绕过首跳 SSRF 校验")
    void redirectIsNotFollowed() {
        server.serveRedirect("/download/redirect", server.url("/download/ok.txt"));
        SourceDocumentDownloader downloader = downloader(properties(true, 1024 * 1024, 3000));

        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> downloader.download(server.url("/download/redirect")));
        assertEquals(IngestFailCode.STORAGE_FAILED, exception.failCode());
        assertFalse(exception.retryable());
    }

    @Test
    @DisplayName("生产默认配置断言：allow-private-addresses=false、max-file-bytes=20MB、超时 2s/30s")
    void productionDefaultsAreSecure() {
        RagIngestProperties defaults = new RagIngestProperties();
        assertFalse(defaults.isAllowPrivateAddresses());
        assertEquals(20L * 1024 * 1024, defaults.getMaxFileBytes());
        assertEquals(2000, defaults.getConnectTimeoutMillis());
        assertEquals(30000, defaults.getReadTimeoutMillis());
        assertEquals(List.of("http", "https"), defaults.getAllowedSchemes());
    }

    private static SourceDocumentDownloader downloader(RagIngestProperties properties) {
        return new SourceDocumentDownloader(properties, new SourceUrlGuard(properties));
    }

    private static RagIngestProperties properties(boolean allowPrivate, long maxFileBytes, int readTimeoutMillis) {
        RagIngestProperties properties = new RagIngestProperties();
        properties.setAllowPrivateAddresses(allowPrivate);
        properties.setMaxFileBytes(maxFileBytes);
        properties.setReadTimeoutMillis(readTimeoutMillis);
        properties.setConnectTimeoutMillis(2000);
        properties.setAllowedSchemes(List.of("http", "https"));
        return properties;
    }
}
