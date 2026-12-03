package com.campuslearn.ai.chat.quality;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.7 query 归一化 / sha256 / preview 脱敏单测（Spec §8.4 缓存 key；§6.5 query_hash/query_preview）。
 *
 * <p>规则冻结（T2.7 交付口径）：
 * <ul>
 *   <li>归一化：trim → 折叠所有空白（空格/制表/换行）为单个空格 → 小写（{@code Locale.ROOT}）；</li>
 *   <li>{@code hash}：原问题 UTF-8 的 sha256，裸 64 位小写 hex（与缓存 key 的归一化哈希区分）；</li>
 *   <li>{@code preview}：先脱敏（邮箱/手机号/身份证号），再折叠空白并截断 200 字符（VARCHAR(200)）。</li>
 * </ul>
 */
class QuerySanitizerTest {

    @Test
    @DisplayName("归一化：trim + 折叠空白 + 小写；null 安全")
    void normalizeTrimsCollapsesAndLowercases() {
        assertEquals("spring boot 自动配置 原理",
                QuerySanitizer.normalize("  Spring   Boot\t自动配置\n原理  "));
        assertEquals("", QuerySanitizer.normalize(null));
        assertEquals("", QuerySanitizer.normalize("   "));
        assertEquals("中文问题", QuerySanitizer.normalize("中文问题"));
    }

    @Test
    @DisplayName("归一化幂等：对已归一化文本再次处理不变")
    void normalizeIsIdempotent() {
        String normalized = QuerySanitizer.normalize("  Spring \t Boot  ");
        assertEquals(normalized, QuerySanitizer.normalize(normalized));
    }

    @Test
    @DisplayName("hash：原问题 sha256 裸 64 位小写 hex（与 JDK 标准向量一致）")
    void hashIsLowercaseSha256OfRawQuestion() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                QuerySanitizer.hash("abc"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                QuerySanitizer.hash(""));
        String hash = QuerySanitizer.hash("Spring Boot 自动配置");
        assertTrue(hash.matches("[0-9a-f]{64}"), "query_hash 必须为裸 64 位小写 hex: " + hash);
        assertFalse(hash.startsWith("0x"));
    }

    @Test
    @DisplayName("hash 使用原问题（不归一化）：大小写/空白不同 → hash 不同")
    void hashDoesNotNormalize() {
        String left = QuerySanitizer.hash("Spring Boot");
        String right = QuerySanitizer.hash("spring boot");
        assertFalse(left.equals(right), "query_hash 必须使用原问题（缓存 key 才使用归一化问题）");
    }

    @Test
    @DisplayName("preview：邮箱/手机号/身份证号脱敏后落库")
    void previewMasksSensitiveValues() {
        String preview = QuerySanitizer.preview("请联系 student@example.com 或 13812345678，身份证 110101199003071234");
        assertTrue(preview.contains("[email]"), "邮箱必须脱敏: " + preview);
        assertTrue(preview.contains("[phone]"), "手机号必须脱敏: " + preview);
        assertTrue(preview.contains("[id]"), "身份证号必须脱敏: " + preview);
        assertFalse(preview.contains("student@example.com"));
        assertFalse(preview.contains("13812345678"));
        assertFalse(preview.contains("110101199003071234"));
    }

    @Test
    @DisplayName("preview：控制字符清理并折叠空白")
    void previewStripsControlCharacters() {
        String preview = QuerySanitizer.preview("a\u0000b\nc\td");
        assertEquals("a b c d", preview);
    }

    @Test
    @DisplayName("preview：超长问题截断 ≤200 字符（VARCHAR(200)）")
    void previewTruncatesTo200Chars() {
        String question = "问".repeat(400);
        String preview = QuerySanitizer.preview(question);
        assertEquals(QuerySanitizer.PREVIEW_MAX_CHARS, preview.length());
        assertEquals(200, QuerySanitizer.PREVIEW_MAX_CHARS);

        String longAscii = "a".repeat(500);
        assertEquals(200, QuerySanitizer.preview(longAscii).length());
    }

    @Test
    @DisplayName("preview：null/空白安全")
    void previewHandlesNull() {
        assertEquals("", QuerySanitizer.preview(null));
        assertEquals("", QuerySanitizer.preview("   "));
    }
}
