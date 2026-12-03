package com.campuslearn.ai.support;

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * 测试侧内部签名实现（独立于生产实现，避免"同一段代码自证"）。
 *
 * <p>严格按 {@code Implements.md} §2.1 公式在测试内重新实现排序/SHA-256/HMAC，
 * 与生产 {@code InternalSignStrings} 互不引用；生产实现的正确性由带固定黄金向量的
 * {@code InternalSignStringsTest} 保证。
 */
public final class InternalSignTestSupport {

    public static final String HEADER_SIGN = "X-Internal-Sign";
    public static final String HEADER_TIMESTAMP = "X-Internal-Timestamp";
    public static final String HEADER_NONCE = "X-Internal-Nonce";
    public static final String HEADER_CALLER = "X-Internal-Caller";
    public static final String HEADER_TRACE = "X-Trace-Id";
    public static final String DEFAULT_CALLER = "business-monolith";

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private InternalSignTestSupport() {
    }

    public static String newNonce() {
        return UUID.randomUUID().toString();
    }

    /**
     * @param rawQuery 原始 query 串（可乱序），无 query 传 null
     */
    public static String sign(String method, String path, String rawQuery, byte[] body,
                              long timestampMillis, String nonce, String secret) {
        String signString = method + "\n"
                + path + "\n"
                + sortedQuery(rawQuery) + "\n"
                + sha256Hex(body) + "\n"
                + timestampMillis + "\n"
                + nonce;
        return hmacSha256Hex(secret, signString);
    }

    public static String sortedQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        List<String[]> pairs = new ArrayList<>();
        for (String entry : rawQuery.split("&")) {
            if (entry.isEmpty()) {
                continue;
            }
            int idx = entry.indexOf('=');
            pairs.add(idx < 0
                    ? new String[] {entry, ""}
                    : new String[] {entry.substring(0, idx), entry.substring(idx + 1)});
        }
        pairs.sort(Comparator.comparing((String[] p) -> p[0]).thenComparing(p -> p[1]));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pairs.size(); i++) {
            if (i > 0) {
                sb.append('&');
            }
            sb.append(pairs.get(i)[0]).append('=').append(pairs.get(i)[1]);
        }
        return sb.toString();
    }

    public static String sha256Hex(byte[] raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw == null ? new byte[0] : raw);
            return hex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String hmacSha256Hex(String secret, String signString) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return hex(mac.doFinal(signString.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 给 MockMvc 请求添加完整内部签名头 + X-Trace-Id。
     */
    public static MockHttpServletRequestBuilder signed(MockHttpServletRequestBuilder builder,
                                                       String method, String path, String rawQuery,
                                                       byte[] body, String secret, String caller,
                                                       long timestampMillis, String nonce, String traceId) {
        return builder
                .header(HEADER_SIGN, sign(method, path, rawQuery, body, timestampMillis, nonce, secret))
                .header(HEADER_TIMESTAMP, Long.toString(timestampMillis))
                .header(HEADER_NONCE, nonce)
                .header(HEADER_CALLER, caller)
                .header(HEADER_TRACE, traceId);
    }

    private static String hex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            chars[i * 2] = HEX[v >>> 4];
            chars[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(chars);
    }
}
