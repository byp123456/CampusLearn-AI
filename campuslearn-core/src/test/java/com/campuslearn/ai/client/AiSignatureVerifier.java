package com.campuslearn.ai.client;

import org.springframework.http.client.ClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 测试侧独立实现的 {@code Implements.md} §2.1 签名验证器。
 *
 * <p>刻意**不复用**生产 {@code InternalSigner}：用 JDK {@link Mac}/{@link MessageDigest}
 * 按契约公式逐字重算，并与 ai-service {@code InternalSignStrings} 的服务端口径一致
 * （原始未解码 query 按 key、同 key 再按 value 字典序）。这样"客户端签名正确"就不是
 * 实现与测试同源的自证。
 */
final class AiSignatureVerifier {

    static final String HEADER_SIGN = "X-Internal-Sign";
    static final String HEADER_TIMESTAMP = "X-Internal-Timestamp";
    static final String HEADER_NONCE = "X-Internal-Nonce";
    static final String HEADER_CALLER = "X-Internal-Caller";
    static final String HEADER_TRACE = "X-Trace-Id";
    static final String CALLER = "business-monolith";

    private static final long TIMESTAMP_WINDOW_MILLIS = 5 * 60 * 1000L;
    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private AiSignatureVerifier() {
    }

    /**
     * 断言请求带齐四个 X-Internal-* 头与 X-Trace-Id，并用独立算法验证 HMAC 与线上字节一致。
     */
    static void assertSigned(ClientHttpRequest request, String secret) throws IOException {
        String sign = request.getHeaders().getFirst(HEADER_SIGN);
        String timestampRaw = request.getHeaders().getFirst(HEADER_TIMESTAMP);
        String nonce = request.getHeaders().getFirst(HEADER_NONCE);
        String caller = request.getHeaders().getFirst(HEADER_CALLER);

        assertThat(sign).as("X-Internal-Sign").matches(HEX_64);
        assertThat(timestampRaw).as("X-Internal-Timestamp").matches("^\\d{13}$");
        assertThat(nonce).as("X-Internal-Nonce").matches(UUID_PATTERN);
        assertThat(caller).as("X-Internal-Caller").isEqualTo(CALLER);
        assertThat(request.getHeaders().getFirst(HEADER_TRACE)).as("X-Trace-Id").isNotBlank();

        long timestamp = Long.parseLong(timestampRaw);
        assertThat(Math.abs(System.currentTimeMillis() - timestamp))
                .as("timestamp must be within the ±5min contract window")
                .isLessThan(TIMESTAMP_WINDOW_MILLIS);

        String signString = buildSignString(
                request.getMethod().name(),
                request.getURI().getRawPath(),
                sortedQueryString(request.getURI().getRawQuery()),
                bodyBytes(request),
                timestamp,
                nonce);
        assertThat(hmacSha256Hex(secret, signString))
                .as("client signature must equal independent §2.1 recomputation")
                .isEqualTo(sign);
    }

    static byte[] bodyBytes(ClientHttpRequest request) {
        if (request instanceof MockClientHttpRequest mock) {
            return mock.getBodyAsBytes();
        }
        return new byte[0];
    }

    /** 与服务端一致：原始 query（未解码）按 key、同 key 再按 value 字典序拼接。 */
    static String sortedQueryString(String rawQuery) {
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

    static String buildSignString(String method, String path, String sortedQueryString, byte[] body,
                                  long timestamp, String nonce) {
        return method + "\n"
                + path + "\n"
                + sortedQueryString + "\n"
                + sha256Hex(body) + "\n"
                + timestamp + "\n"
                + nonce;
    }

    static String sha256Hex(byte[] raw) {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(raw == null ? new byte[0] : raw));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    static String hmacSha256Hex(String secret, String signString) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return toHex(mac.doFinal(signString.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
