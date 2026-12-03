package com.campuslearn.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 业务单体 → ai-service 适配层配置（{@code app.ai.*}）。
 *
 * <p>默认值对齐 {@code docs/spec/M2-ai-chat.md} §8.5/§9：connect 2s / 端口 8081
 * （禁止无限等待；超时可用环境变量覆盖）。
 *
 * <p>R-2（2026-12-03）：read 默认由 5s 调整为 25s——业务读超时必须覆盖 ai-service 内部
 * DashScope read 20s（{@code spring.ai.dashscope.read-timeout}）+ 兜底返回，否则真实模型延迟
 * （实测 P50≈7s、P95≈12s）会被业务侧先判超时并降级为 AI_BUSY。ingest/search 等短请求耗远低于该上限。
 *
 * <p>RED-06：{@code internal-sign.secret/secret-next} 只从环境变量占位（{@code INTERNAL_SIGN_SECRET} /
 * {@code INTERNAL_SIGN_SECRET_NEXT}）注入，仓库内不得出现真实密钥；密钥也不能打印进日志。
 */
@ConfigurationProperties(prefix = "app.ai")
public record InternalAiProperties(
        @DefaultValue("http://127.0.0.1:8081") String baseUrl,
        @DefaultValue("2000") int connectTimeoutMs,
        @DefaultValue("25000") int readTimeoutMs,
        @DefaultValue("business-monolith") String caller,
        @DefaultValue InternalSign internalSign) {

    public static final String DEFAULT_BASE_URL = "http://127.0.0.1:8081";
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 2000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 25000;
    public static final String DEFAULT_CALLER = "business-monolith";

    public InternalAiProperties {
        baseUrl = normalizeBaseUrl(baseUrl);
        connectTimeoutMs = connectTimeoutMs > 0 ? connectTimeoutMs : DEFAULT_CONNECT_TIMEOUT_MS;
        readTimeoutMs = readTimeoutMs > 0 ? readTimeoutMs : DEFAULT_READ_TIMEOUT_MS;
        caller = (caller == null || caller.isBlank()) ? DEFAULT_CALLER : caller.trim();
        internalSign = internalSign == null ? new InternalSign("", "") : internalSign;
    }

    /** 实际签名密钥：优先 secret；为空时（双密钥轮换窗口）回退 secret-next。 */
    public String effectiveSecret() {
        return internalSign.effectiveSecret();
    }

    /** 签名密钥是否已配置（未配置时客户端直接降级，不发出无签名请求）。 */
    public boolean signingConfigured() {
        return !effectiveSecret().isBlank();
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        String normalized = baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    /**
     * 内部签名密钥对（§2.3 双密钥轮换）。
     */
    public record InternalSign(@DefaultValue("") String secret, @DefaultValue("") String secretNext) {

        public InternalSign {
            secret = secret == null ? "" : secret;
            secretNext = secretNext == null ? "" : secretNext;
        }

        public String effectiveSecret() {
            return !secret.isBlank() ? secret : secretNext;
        }
    }
}
