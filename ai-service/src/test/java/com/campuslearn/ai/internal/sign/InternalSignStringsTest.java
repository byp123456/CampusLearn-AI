package com.campuslearn.ai.internal.sign;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内部签名纯函数契约测试（{@code Implements.md} §2.1，逐字实现）。
 *
 * <p>使用外部工具（PowerShell/.NET SHA256+HMACSHA256）预计算的固定黄金向量，
 * 避免"生产实现与测试实现同源"导致的自证陷阱；固定值 = 契约冻结向量。
 */
class InternalSignStringsTest {

    /** 空 body 的 sha256（契约 §2.1：无 body 时为空串的 sha256）。 */
    private static final String EMPTY_BODY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    /** 黄金向量输入：UTF-8 含中文 body。 */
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
    /** HMAC-SHA256(signString, "golden-secret") 小写 hex（外部工具预计算）。 */
    private static final String GOLDEN_SIGNATURE =
            "8f744cc58aaef4dbb2e72925eeda549b72c6e186dc93c7e4f616e22130a3ed7d";

    @Test
    @DisplayName("§2.1 无 query/无 body 的签名串逐字匹配契约")
    void buildSignString_contractGoldenVector() {
        String actual = InternalSignStrings.buildSignString(
                "GET", "/internal/v1/health", "", new byte[0], GOLDEN_TIMESTAMP, "nonce-0001");
        String expected = "GET\n/internal/v1/health\n\n"
                + EMPTY_BODY_SHA256 + "\n"
                + GOLDEN_TIMESTAMP + "\n"
                + "nonce-0001";
        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("§2.1 query 按 key 字典序排序（同 key 再按 value 排序）")
    void sortedQueryString_sortsByKeyThenValue() {
        assertEquals("a=1&b=2", InternalSignStrings.sortedQueryString(GOLDEN_RAW_QUERY));
        assertEquals("a=0&a=1&b=2", InternalSignStrings.sortedQueryString("b=2&a=1&a=0"));
        assertEquals("", InternalSignStrings.sortedQueryString(null));
        assertEquals("", InternalSignStrings.sortedQueryString(""));
        assertEquals("flag=", InternalSignStrings.sortedQueryString("flag"));
    }

    @Test
    @DisplayName("§2.1 空 body 的 sha256 为固定值")
    void sha256Hex_emptyBodyKnownVector() {
        assertEquals(EMPTY_BODY_SHA256, InternalSignStrings.sha256Hex(new byte[0]));
        assertEquals(EMPTY_BODY_SHA256, InternalSignStrings.sha256Hex(null));
    }

    @Test
    @DisplayName("§2.1 含中文 body 的原始 UTF-8 字节 sha256")
    void sha256Hex_utf8Body() {
        assertEquals(GOLDEN_BODY_SHA256,
                InternalSignStrings.sha256Hex(GOLDEN_BODY.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("§2.1 签名串 + HMAC-SHA256 小写 hex 匹配外部黄金向量")
    void buildSignString_andHmac_matchGoldenVector() {
        String signString = InternalSignStrings.buildSignString(
                GOLDEN_METHOD, GOLDEN_PATH,
                InternalSignStrings.sortedQueryString(GOLDEN_RAW_QUERY),
                GOLDEN_BODY.getBytes(StandardCharsets.UTF_8),
                GOLDEN_TIMESTAMP, GOLDEN_NONCE);

        String expectedSignString = "POST\n/internal/v1/chat\na=1&b=2\n"
                + GOLDEN_BODY_SHA256 + "\n"
                + GOLDEN_TIMESTAMP + "\n"
                + GOLDEN_NONCE;
        assertEquals(expectedSignString, signString);
        assertEquals(GOLDEN_SIGNATURE, InternalSignStrings.hmacSha256Hex(GOLDEN_SECRET, signString));
    }

    @Test
    @DisplayName("签名比较为常量时间且大小写 hex 容忍")
    void constantTimeEquals_hexCaseInsensitive() {
        assertTrue(InternalSignStrings.constantTimeEquals(GOLDEN_SIGNATURE, GOLDEN_SIGNATURE));
        assertTrue(InternalSignStrings.constantTimeEquals("ABCDEF", "abcdef"));
        assertFalse(InternalSignStrings.constantTimeEquals(GOLDEN_SIGNATURE, GOLDEN_SIGNATURE + "0"));
        assertFalse(InternalSignStrings.constantTimeEquals(null, GOLDEN_SIGNATURE));
    }
}
