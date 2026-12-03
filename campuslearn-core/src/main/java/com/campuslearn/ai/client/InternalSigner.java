package com.campuslearn.ai.client;

import com.campuslearn.ai.exception.AiServiceUnavailableException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 内部服务签名（{@code Implements.md} §2.1 逐字实现，纯工具类，不依赖 Spring）。
 *
 * <pre>
 * signString = HTTP_METHOD + "\n"
 *            + PATH + "\n"
 *            + sortedQueryString + "\n"
 *            + sha256Hex(requestBody) + "\n"
 *            + timestamp + "\n"
 *            + nonce
 * signature  = HMAC-SHA256(signString, secret) 小写 hex
 * </pre>
 *
 * <ul>
 *   <li>{@code PATH}：不含域名与 query，如 {@code /internal/v1/chat}；</li>
 *   <li>{@code sortedQueryString}：按 key 字典序 {@code k1=v1&k2=v2}，无 query 为空串；
 *       服务端（ai-service）用请求原始未解码串重建，故客户端必须把<b>最终发到线上的编码值</b>参与签名；</li>
 *   <li>body 使用<b>原始 UTF-8 字节</b>；无 body 时为空串的 sha256；</li>
 *   <li>密钥只来自 {@code INTERNAL_SIGN_SECRET} 环境变量（RED-06），不可硬编码、不入库、不入日志；
 *       双密钥轮换期间优先用 {@code secret}，仅当 {@code secret} 为空时以 {@code secret-next} 兜底。</li>
 * </ul>
 *
 * <p>时间戳与 nonce 由调用方在签名时生成（非线程安全状态，本类无可变状态，可多线程复用）。
 */
public final class InternalSigner {

    public static final String HEADER_SIGN = "X-Internal-Sign";
    public static final String HEADER_TIMESTAMP = "X-Internal-Timestamp";
    public static final String HEADER_NONCE = "X-Internal-Nonce";
    public static final String HEADER_CALLER = "X-Internal-Caller";

    /** 契约 §2.2 固定 caller 值。 */
    public static final String DEFAULT_CALLER = "business-monolith";

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final String HMAC_SHA256 = "HmacSHA256";

    private final String secret;
    private final String caller;

    /**
     * @param secret     当前签名密钥（{@code INTERNAL_SIGN_SECRET}）
     * @param secretNext 下一密钥（轮换窗口兜底，{@code INTERNAL_SIGN_SECRET_NEXT}，可为空）
     * @param caller     调用方标识，缺省 {@link #DEFAULT_CALLER}
     */
    public InternalSigner(String secret, String secretNext, String caller) {
        if (!isBlank(secret)) {
            this.secret = secret;
        } else if (!isBlank(secretNext)) {
            this.secret = secretNext;
        } else {
            this.secret = "";
        }
        this.caller = isBlank(caller) ? DEFAULT_CALLER : caller;
    }

    /** 签名密钥是否已配置；未配置时 {@link #sign} 抛 {@link AiServiceUnavailableException}（调用方降级）。 */
    public boolean configured() {
        return !secret.isEmpty();
    }

    /**
     * 生成一次请求的签名与四个请求头值（时间戳取当前毫秒、nonce 为随机 UUID）。
     */
    public SignedHeaders sign(String method, String path, String sortedQueryString, byte[] rawBody) {
        return sign(method, path, sortedQueryString, rawBody,
                System.currentTimeMillis(), UUID.randomUUID().toString());
    }

    /**
     * 指定 timestamp/nonce 的签名（黄金向量测试与重放调试用；生产走自动生成重载）。
     */
    public SignedHeaders sign(String method, String path, String sortedQueryString, byte[] rawBody,
                              long timestamp, String nonce) {
        if (!configured()) {
            throw AiServiceUnavailableException.signingNotConfigured(method + " " + path);
        }
        String signString = buildSignString(method, path, sortedQueryString, rawBody, timestamp, nonce);
        return new SignedHeaders(hmacSha256Hex(secret, signString),
                Long.toString(timestamp), nonce, caller);
    }

    /**
     * 构造签名串（不含密钥，可用于日志排查/黄金向量断言）。
     */
    public static String buildSignString(String method, String path, String sortedQueryString,
                                         byte[] rawBody, long timestamp, String nonce) {
        String query = sortedQueryString == null ? "" : sortedQueryString;
        byte[] body = rawBody == null ? new byte[0] : rawBody;
        return method + "\n"
                + path + "\n"
                + query + "\n"
                + sha256Hex(body) + "\n"
                + timestamp + "\n"
                + nonce;
    }

    /**
     * 服务端口径：原始 query 串（未解码）→ 按 key 字典序、同 key 再按 value 字典序的 {@code k1=v1&k2=v2}。
     *
     * <p>与 ai-service {@code InternalSignStrings#sortedQueryString} 逐字一致，供跨服务黄金向量互验。
     */
    public static String sortedQueryString(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        List<String[]> pairs = new ArrayList<>();
        for (String part : rawQuery.split("&")) {
            if (part.isEmpty()) {
                continue;
            }
            int idx = part.indexOf('=');
            String key = idx < 0 ? part : part.substring(0, idx);
            String value = idx < 0 ? "" : part.substring(idx + 1);
            pairs.add(new String[] {key, value});
        }
        pairs.sort(Comparator.comparing((String[] pair) -> pair[0]).thenComparing(pair -> pair[1]));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pairs.size(); i++) {
            if (i > 0) {
                sb.append('&');
            }
            sb.append(pairs.get(i)[0]).append('=').append(pairs.get(i)[1]);
        }
        return sb.toString();
    }

    /**
     * 客户端口径：把 query 参数规范化成最终发到线上的 {@code k1=v1&k2=v2}。
     *
     * <p>key/value 先按 {@link #queryEncode} 编码，再按编码后的 key、value 字典序排序——保证
     * 与服务端对原始 query 串重新排序的结果一致；null 值省略（可选参数）。
     */
    public static String canonicalQueryString(Map<String, String> queryParams) {
        if (queryParams == null || queryParams.isEmpty()) {
            return "";
        }
        List<String[]> pairs = new ArrayList<>(queryParams.size());
        for (Map.Entry<String, String> entry : queryParams.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            pairs.add(new String[] {queryEncode(entry.getKey()), queryEncode(entry.getValue())});
        }
        pairs.sort(Comparator.comparing((String[] pair) -> pair[0]).thenComparing(pair -> pair[1]));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pairs.size(); i++) {
            if (i > 0) {
                sb.append('&');
            }
            sb.append(pairs.get(i)[0]).append('=').append(pairs.get(i)[1]);
        }
        return sb.toString();
    }

    /**
     * 契约未细化 value 编码，采用 {@link URLEncoder}（UTF-8）并把表单风格的 {@code +} 归一为 RFC 3986 的
     * {@code %20}；规则由测试固化，禁止静默变更（否则签名对端不兼容）。
     */
    public static String queryEncode(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** SHA-256 小写 hex；null 视为空字节。 */
    public static String sha256Hex(byte[] raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return toHex(digest.digest(raw == null ? new byte[0] : raw));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** HMAC-SHA256 小写 hex；secret 为空字符串时由调用方先做配置校验。 */
    public static String hmacSha256Hex(String secret, String signString) {
        if (secret == null) {
            throw new IllegalArgumentException("secret must not be null");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            return toHex(mac.doFinal(signString.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static String toHex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            chars[i * 2] = HEX[value >>> 4];
            chars[i * 2 + 1] = HEX[value & 0x0F];
        }
        return new String(chars);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 一次请求的四个内部签名请求头值（§2.2）。
     */
    public record SignedHeaders(String sign, String timestamp, String nonce, String caller) {

        /** 转 HTTP header 映射（顺序稳定，便于日志/断言）。 */
        public Map<String, String> toHeaderMap() {
            Map<String, String> headers = new LinkedHashMap<>(4);
            headers.put(HEADER_SIGN, sign);
            headers.put(HEADER_TIMESTAMP, timestamp);
            headers.put(HEADER_NONCE, nonce);
            headers.put(HEADER_CALLER, caller);
            return headers;
        }
    }
}
