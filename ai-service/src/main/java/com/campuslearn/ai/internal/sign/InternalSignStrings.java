package com.campuslearn.ai.internal.sign;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 内部签名纯函数（{@code Implements.md} §2.1，逐字实现）。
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
 * <p>无 query 时 {@code sortedQueryString} 为空串；无 body 时为空串的 sha256。
 * 为保持与调用方一致的线上字节口径，sortedQueryString 使用请求原始（未解码）key/value
 * 按 key 字典序拼接，key 相同再按 value 排序以保证确定性。
 */
public final class InternalSignStrings {

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final String HMAC_SHA256 = "HmacSHA256";

    private InternalSignStrings() {
    }

    /**
     * 构造签名串（不含密钥）。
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
     * 原始 query 串 → 按 key 字典序的 k1=v1&amp;k2=v2；无 query 返回空串。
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

    /**
     * SHA-256 小写 hex。
     */
    public static String sha256Hex(byte[] raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return toHex(digest.digest(raw == null ? new byte[0] : raw));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /**
     * HMAC-SHA256 小写 hex。
     */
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

    /**
     * 常量时间比较，避免签名比较的时序侧信道。
     */
    public static boolean constantTimeEquals(String expectedHex, String actualHex) {
        if (expectedHex == null || actualHex == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedHex.toLowerCase().getBytes(StandardCharsets.UTF_8),
                actualHex.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    private static String toHex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            chars[i * 2] = HEX[v >>> 4];
            chars[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(chars);
    }
}
