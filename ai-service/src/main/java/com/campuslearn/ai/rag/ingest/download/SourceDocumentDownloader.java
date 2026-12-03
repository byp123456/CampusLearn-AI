package com.campuslearn.ai.rag.ingest.download;

import com.campuslearn.ai.config.RagIngestProperties;
import com.campuslearn.ai.rag.ingest.IngestFailCode;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/**
 * 下载源文档（Java 11+ {@link HttpClient}，不引入额外 HTTP 组件）。
 *
 * <p>安全/稳定性约束（T2.4 要求）：
 * <ul>
 *   <li>只允许 {@link SourceUrlGuard} 校验通过的 http/https 地址（禁止 file://、内网/回环 SSRF）；</li>
 *   <li>connect 2s / read 30s（{@code app.ai.rag.ingest.*} 可配），禁止跟随重定向；</li>
 *   <li>最大文件大小默认 20MB：Content-Length 预检 + 流式读取硬上限，双重防护；</li>
 *   <li>失败分类映射 {@link IngestFailCode}：4xx→STORAGE_FAILED(不可重试)、5xx→STORAGE_FAILED(可重试)、
 *       超时→TIMEOUT(可重试)、连接/读失败→STORAGE_FAILED(可重试)、超限/违规→STORAGE_FAILED(不可重试)。</li>
 * </ul>
 */
@Slf4j
@Component
public class SourceDocumentDownloader {

    private static final int BUFFER_SIZE = 8192;

    private final RagIngestProperties properties;
    private final SourceUrlGuard sourceUrlGuard;
    private final HttpClient httpClient;

    public SourceDocumentDownloader(RagIngestProperties properties, SourceUrlGuard sourceUrlGuard) {
        this.properties = properties;
        this.sourceUrlGuard = sourceUrlGuard;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMillis()))
                // 禁止重定向：防止 302 绕过首跳 SSRF 校验（基础防护的一部分）
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public DownloadedDocument download(String sourceUrl) {
        URI uri = sourceUrlGuard.validate(sourceUrl);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(properties.getReadTimeoutMillis()))
                .header("User-Agent", "campuslearn-ai-ingest/1.0")
                .GET()
                .build();

        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException e) {
            throw new IngestFailureException(IngestFailCode.TIMEOUT, true, "源文件下载超时", e);
        } catch (IOException e) {
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, true, "源文件下载失败", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IngestFailureException(IngestFailCode.TIMEOUT, true, "源文件下载被中断", e);
        }

        int status = response.statusCode();
        if (status >= 400 && status < 500) {
            closeQuietly(response);
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, false,
                    "源文件不存在或不可访问（HTTP " + status + "）");
        }
        if (status >= 500) {
            closeQuietly(response);
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, true,
                    "源存储异常（HTTP " + status + "）");
        }
        if (status < 200 || status >= 300) {
            closeQuietly(response);
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, false,
                    "源文件响应异常（HTTP " + status + "）");
        }

        String contentLength = response.headers().firstValue("Content-Length").orElse(null);
        if (contentLength != null) {
            try {
                if (Long.parseLong(contentLength.trim()) > properties.getMaxFileBytes()) {
                    closeQuietly(response);
                    throw tooLarge();
                }
            } catch (NumberFormatException ignored) {
                // 非法 Content-Length 交由流式读取硬上限兜底
            }
        }

        try (InputStream input = response.body()) {
            byte[] content = readAtMost(input, properties.getMaxFileBytes());
            if (content.length == 0) {
                throw new IngestFailureException(IngestFailCode.PARSE_FAILED, false, "源文件内容为空");
            }
            String contentType = response.headers().firstValue("Content-Type").orElse(null);
            return new DownloadedDocument(content, contentType);
        } catch (HttpTimeoutException e) {
            throw new IngestFailureException(IngestFailCode.TIMEOUT, true, "读取源文件超时", e);
        } catch (IOException e) {
            throw new IngestFailureException(IngestFailCode.STORAGE_FAILED, true, "读取源文件失败", e);
        }
    }

    private byte[] readAtMost(InputStream input, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw tooLarge();
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static IngestFailureException tooLarge() {
        return new IngestFailureException(IngestFailCode.STORAGE_FAILED, false, "源文件超过大小上限");
    }

    private static void closeQuietly(HttpResponse<InputStream> response) {
        try {
            response.body().close();
        } catch (IOException e) {
            log.debug("failed to close http response body, ignored");
        }
    }
}
