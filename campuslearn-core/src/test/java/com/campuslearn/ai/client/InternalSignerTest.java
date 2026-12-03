package com.campuslearn.ai.client;

import com.campuslearn.ai.exception.AiServiceUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 内部签名组件契约测试（{@code Implements.md} §2.1，逐字实现）。
 *
 * <p>黄金向量与 ai-service {@code InternalSignStringsTest} <b>完全一致</b>（跨服务冻结向量）：
 * 业务侧客户端算出的 HMAC 与 ai-service 验签过滤器期望值相同，即为契约级互验。
 */
class InternalSignerTest {

    /** 空 body 的 sha256（契约 §2.1：无 body 时为空串的 sha256）。 */
    private static final String EMPTY_BODY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    /** 与 ai-service 侧同一黄金向量。 */
    private static final String GOLDEN_SECRET = "golden-secret";
    private static final String GOLDEN_METHOD = "POST";
    private static final String GOLDEN_PATH = "/internal/v1/chat";
    private static final String GOLDEN_RAW_QUERY = "b=2&a=1";
    private static final String GOLDEN_SORTED_QUERY = "a=1&b=2";
    private static final String GOLDEN_BODY = "{\"question\":\"你好\",\"courseId\":20001}";
    private static final String GOLDEN_BODY_SHA256 =
            "d18e61073bda0d06fcb194a8716fd6d5cd2cd044966092e9c35bebff0f67955e";
    private static final long GOLDEN_TIMESTAMP = 1700000000000L;
    private static final String GOLDEN_NONCE = "11111111-1111-1111-1111-111111111111";
    private static final String GOLDEN_SIGNATURE =
            "8f744cc58aaef4dbb2e72925eeda549b72c6e186dc93c7e4f616e22130a3ed7d";

    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
    private static final Pattern HEX_64 = Pattern.compile("^[0-9a-f]{64}$");

    private final InternalSigner signer = new InternalSigner("unit-secret", "", "business-monolith");

    @Test
    @DisplayName("§2.1 无 query/无 body 的签名串逐字匹配契约")
    void buildSignString_contractLiteral() {
        String signString = InternalSigner.buildSignString(
                "GET", "/internal/v1/health", "", new byte[0], GOLDEN_TIMESTAMP, "nonce-0001");

        String expected = "GET\n/internal/v1/health\n\n"
                + EMPTY_BODY_SHA256 + "\n"
                + GOLDEN_TIMESTAMP + "\n"
                + "nonce-0001";
        assertThat(signString).isEqualTo(expected);
    }

    @Test
    @DisplayName("§2.1 空 body / UTF-8 中文 body 的 sha256 固定值")
    void sha256Hex_knownVectors() {
        assertThat(InternalSigner.sha256Hex(new byte[0])).isEqualTo(EMPTY_BODY_SHA256);
        assertThat(InternalSigner.sha256Hex(null)).isEqualTo(EMPTY_BODY_SHA256);
        assertThat(InternalSigner.sha256Hex(GOLDEN_BODY.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(GOLDEN_BODY_SHA256);
    }

    @Test
    @DisplayName("黄金向量：与 ai-service 验签实现产出同一签名（跨服务互验）")
    void sign_matchesAiServiceGoldenVector() {
        InternalSigner goldenSigner = new InternalSigner(GOLDEN_SECRET, "", "business-monolith");

        // 走服务端口径：原始 query 排序后再签名；ai-service 过滤器正是这样重建签名串。
        InternalSigner.SignedHeaders signed = goldenSigner.sign(
                GOLDEN_METHOD, GOLDEN_PATH,
                InternalSigner.sortedQueryString(GOLDEN_RAW_QUERY),
                GOLDEN_BODY.getBytes(StandardCharsets.UTF_8),
                GOLDEN_TIMESTAMP, GOLDEN_NONCE);

        String expectedSignString = "POST\n/internal/v1/chat\na=1&b=2\n"
                + GOLDEN_BODY_SHA256 + "\n"
                + GOLDEN_TIMESTAMP + "\n"
                + GOLDEN_NONCE;
        assertThat(InternalSigner.buildSignString(
                GOLDEN_METHOD, GOLDEN_PATH, GOLDEN_SORTED_QUERY,
                GOLDEN_BODY.getBytes(StandardCharsets.UTF_8), GOLDEN_TIMESTAMP, GOLDEN_NONCE))
                .isEqualTo(expectedSignString);
        assertThat(signed.sign()).isEqualTo(GOLDEN_SIGNATURE);
        assertThat(signed.timestamp()).isEqualTo(Long.toString(GOLDEN_TIMESTAMP));
        assertThat(signed.nonce()).isEqualTo(GOLDEN_NONCE);
        assertThat(signed.caller()).isEqualTo("business-monolith");
    }

    @Test
    @DisplayName("§2.1 query 按 key 字典序排序（同 key 再按 value 排序）")
    void sortedQueryString_sortsRawPairsLikeServer() {
        assertThat(InternalSigner.sortedQueryString(GOLDEN_RAW_QUERY)).isEqualTo("a=1&b=2");
        assertThat(InternalSigner.sortedQueryString("b=2&a=1&a=0")).isEqualTo("a=0&a=1&b=2");
        assertThat(InternalSigner.sortedQueryString(null)).isEmpty();
        assertThat(InternalSigner.sortedQueryString("")).isEmpty();
        assertThat(InternalSigner.sortedQueryString("flag")).isEqualTo("flag=");
    }

    @Test
    @DisplayName("客户端 query 规范化：key 排序、value 编码、null 值省略")
    void canonicalQueryString_sortsAndEncodes() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("b", "2");
        params.put("a", "1");
        assertThat(InternalSigner.canonicalQueryString(params)).isEqualTo("a=1&b=2");
        assertThat(InternalSigner.canonicalQueryString(Map.of())).isEmpty();
        assertThat(InternalSigner.canonicalQueryString(null)).isEmpty();

        Map<String, String> withNull = new LinkedHashMap<>();
        withNull.put("courseId", null);
        withNull.put("page", "1");
        assertThat(InternalSigner.canonicalQueryString(withNull)).isEqualTo("page=1");

        Map<String, String> encoded = new LinkedHashMap<>();
        encoded.put("query", "hi world");
        assertThat(InternalSigner.canonicalQueryString(encoded)).isEqualTo("query=hi%20world");
    }

    @Test
    @DisplayName("query value 编码规则冻结（URLEncoder 派生，空格归一 %20）")
    void queryEncode_freezesEncodingRules() {
        assertThat(InternalSigner.queryEncode("hello world")).isEqualTo("hello%20world");
        assertThat(InternalSigner.queryEncode("a+b")).isEqualTo("a%2Bb");
        assertThat(InternalSigner.queryEncode("中文")).isEqualTo("%E4%B8%AD%E6%96%87");
        assertThat(InternalSigner.queryEncode("a&b=c")).isEqualTo("a%26b%3Dc");
        assertThat(InternalSigner.queryEncode("courseId")).isEqualTo("courseId");
    }

    @Test
    @DisplayName("timestamp 与 nonce 参与签名：任一变化 → 签名不同")
    void timestampAndNonce_participateInSignature() {
        byte[] body = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String nonceA = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        String nonceB = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

        InternalSigner.SignedHeaders base = signer.sign("POST", "/internal/v1/rag/search", "", body, 1700000000000L, nonceA);
        InternalSigner.SignedHeaders same = signer.sign("POST", "/internal/v1/rag/search", "", body, 1700000000000L, nonceA);
        InternalSigner.SignedHeaders otherTimestamp = signer.sign("POST", "/internal/v1/rag/search", "", body, 1700000000001L, nonceA);
        InternalSigner.SignedHeaders otherNonce = signer.sign("POST", "/internal/v1/rag/search", "", body, 1700000000000L, nonceB);

        assertThat(same.sign()).isEqualTo(base.sign());
        assertThat(otherTimestamp.sign()).isNotEqualTo(base.sign());
        assertThat(otherNonce.sign()).isNotEqualTo(base.sign());
        assertThat(InternalSigner.buildSignString("POST", "/internal/v1/rag/search", "", body,
                1700000000000L, nonceA))
                .contains("\n1700000000000\n" + nonceA);
    }

    @Test
    @DisplayName("签名返回四个 X-Internal-* 请求头值")
    void sign_returnsFourHeaderValues() {
        InternalSigner.SignedHeaders headers = signer.sign("GET", "/internal/v1/health", "", new byte[0]);

        Map<String, String> map = headers.toHeaderMap();
        assertThat(map).containsOnlyKeys(
                "X-Internal-Sign", "X-Internal-Timestamp", "X-Internal-Nonce", "X-Internal-Caller");
        assertThat(map.get("X-Internal-Sign")).matches(HEX_64);
        assertThat(map.get("X-Internal-Timestamp")).matches("^\\d{13}$");
        assertThat(map.get("X-Internal-Nonce")).matches(UUID_PATTERN);
        assertThat(map.get("X-Internal-Caller")).isEqualTo("business-monolith");
    }

    @Test
    @DisplayName("caller 可配置，并由 X-Internal-Caller 头携带")
    void sign_usesConfiguredCaller() {
        InternalSigner custom = new InternalSigner("unit-secret", "", "another-monolith");
        assertThat(custom.sign("GET", "/internal/v1/health", "", new byte[0]).toHeaderMap()
                .get("X-Internal-Caller")).isEqualTo("another-monolith");
    }

    @Test
    @DisplayName("nonce 为 UUID 且每次签名均唯一（防重放前提）")
    void sign_generatesUniqueUuidNonces() {
        Set<String> nonces = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String nonce = signer.sign("GET", "/internal/v1/health", "", new byte[0]).nonce();
            assertThat(nonce).matches(UUID_PATTERN);
            assertThat(nonces.add(nonce)).as("nonce #%d must be unique", i).isTrue();
        }
    }

    @Test
    @DisplayName("双密钥轮换：优先 secret（未配置时 secret-next 兜底）")
    void dualSecret_prefersSecretAndFallsBackToSecretNext() {
        byte[] empty = new byte[0];
        String signString = InternalSigner.buildSignString(
                "GET", "/internal/v1/health", "", empty, 1700000000000L, GOLDEN_NONCE);

        InternalSigner dual = new InternalSigner("primary-secret", "next-secret", "business-monolith");
        InternalSigner rotation = new InternalSigner("", "next-secret", "business-monolith");

        assertThat(dual.configured()).isTrue();
        assertThat(dual.sign("GET", "/internal/v1/health", "", empty, 1700000000000L, GOLDEN_NONCE).sign())
                .isEqualTo(InternalSigner.hmacSha256Hex("primary-secret", signString));
        assertThat(rotation.configured()).isTrue();
        assertThat(rotation.sign("GET", "/internal/v1/health", "", empty, 1700000000000L, GOLDEN_NONCE).sign())
                .isEqualTo(InternalSigner.hmacSha256Hex("next-secret", signString));
    }

    @Test
    @DisplayName("密钥未配置时签名失败并抛 AiServiceUnavailableException（可被 T2.9 降级捕获）")
    void sign_withoutConfiguredSecret_throwsUnavailable() {
        InternalSigner unsigned = new InternalSigner("", " ", "business-monolith");
        assertThat(unsigned.configured()).isFalse();

        assertThatThrownBy(() -> unsigned.sign("GET", "/internal/v1/health", "", new byte[0]))
                .isInstanceOf(AiServiceUnavailableException.class)
                .hasMessageNotContaining("secret")
                .hasMessageNotContaining("INTERNAL_SIGN_SECRET");
    }

    @Test
    @DisplayName("body 原始字节参与签名：内容不同 → 签名不同")
    void sign_usesRawBodyBytes() {
        InternalSigner.SignedHeaders a = signer.sign("POST", "/internal/v1/rag/search", "",
                "{\"q\":\"a\"}".getBytes(StandardCharsets.UTF_8), 1700000000000L, GOLDEN_NONCE);
        InternalSigner.SignedHeaders b = signer.sign("POST", "/internal/v1/rag/search", "",
                "{\"q\":\"b\"}".getBytes(StandardCharsets.UTF_8), 1700000000000L, GOLDEN_NONCE);
        assertThat(a.sign()).isNotEqualTo(b.sign());
    }
}
