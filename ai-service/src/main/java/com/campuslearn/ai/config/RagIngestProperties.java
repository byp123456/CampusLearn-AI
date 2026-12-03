package com.campuslearn.ai.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * RAG 入库参数（对齐 {@code docs/spec/M2-ai-chat.md} v0.2 §6/§8.1/§9、T2.4 交付要求）。
 *
 * <p>下载侧安全边界（SSRF/超时/大小）全部配置化，禁止硬编码：
 * <ul>
 *   <li>{@code max-file-bytes}：单文档最大字节数，默认 20MB；</li>
 *   <li>{@code connect-timeout-millis}/{@code read-timeout-millis}：HTTP 客户端超时，默认 2s/30s；</li>
 *   <li>{@code allowed-schemes}：只允许 http/https（禁止 file:// 等本地协议）；</li>
 *   <li>{@code allow-private-addresses}：**默认 false**（拒绝 localhost/回环/内网/链路本地地址）。
 *       仅 test profile 为本地 JDK HttpServer fixture 打开，生产必须保持 false；</li>
 *   <li>{@code max-chunks}：单文档 chunk 数上限，防止异常内容炸库（超出按 PARSE_FAILED 处理）。</li>
 * </ul>
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.ai.rag.ingest")
public class RagIngestProperties {

    /** 单文档最大字节数，默认 20MB。 */
    private long maxFileBytes = 20L * 1024 * 1024;
    /** HTTP connect 超时（毫秒），默认 2000ms。 */
    private int connectTimeoutMillis = 2000;
    /** HTTP read 超时（毫秒），默认 30000ms。 */
    private int readTimeoutMillis = 30000;
    /** 允许的下载协议（小写），默认 http/https。 */
    private List<String> allowedSchemes = List.of("http", "https");
    /** 是否允许下载私网/回环地址；生产必须为 false（SSRF 基础防护）。 */
    private boolean allowPrivateAddresses = false;
    /** 单文档 chunk 数上限，默认 5000。 */
    private int maxChunks = 5000;
}
