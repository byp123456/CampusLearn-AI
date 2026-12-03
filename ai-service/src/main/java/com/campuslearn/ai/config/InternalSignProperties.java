package com.campuslearn.ai.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 内部签名配置（对齐 {@code Implements.md} §2.3 / T2.1 交付要求）。
 *
 * <p>密钥只来自环境变量（RED-06）：{@code INTERNAL_SIGN_SECRET} / {@code INTERNAL_SIGN_SECRET_NEXT}；
 * 支持双密钥轮换——请求签名与任一非空密钥匹配即通过。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.internal-sign")
public class InternalSignProperties {

    /** 当前签名密钥（环境变量 INTERNAL_SIGN_SECRET，禁止入仓/入日志）。 */
    private String secret = "";
    /** 轮换期备用密钥（环境变量 INTERNAL_SIGN_SECRET_NEXT），可为空。 */
    private String secretNext = "";
    /** 时间戳允许偏差（秒），默认 ±300s。 */
    private long timestampWindowSeconds = 300;
    /** 允许的内部调用方（契约 §2.2：business-monolith）。 */
    private String allowedCaller = "business-monolith";
    /** nonce Redis key 前缀（TTL 与时间窗一致）。 */
    private String nonceKeyPrefix = "ai:internal:nonce:";
}
