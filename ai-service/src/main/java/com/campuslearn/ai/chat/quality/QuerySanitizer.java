package com.campuslearn.ai.chat.quality;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 低置信 query 的归一化 / 哈希 / 脱敏预览（T2.7；Spec §8.4 缓存 key、§6.5 质量数据）。
 *
 * <p>三个口径严格区分（防止缓存与质量数据混用哈希）：
 * <ul>
 *   <li>{@link #normalize(String)}：trim → 折叠所有空白为单空格 → 小写（{@code Locale.ROOT}），
 *       用于低置信缓存 key 的问题部分；</li>
 *   <li>{@link #hash(String)}：<b>原问题</b> UTF-8 的 sha256，裸 64 位小写 hex（{@code low_confidence_queries.query_hash}，
 *       与内部接口 contentHash 同格式）；</li>
 *   <li>{@link #preview(String)}：邮箱/手机号/身份证号脱敏 → 控制字符替换 → 折叠空白 → 截断 200 字符
 *       （{@code query_preview VARCHAR(200)}；日志/质量台不出现明文敏感信息）。</li>
 * </ul>
 */
public final class QuerySanitizer {

    /** {@code low_confidence_queries.query_preview VARCHAR(200)}。 */
    public static final int PREVIEW_MAX_CHARS = 200;

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cntrl}&&[^\\s]]");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern MOBILE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)\\d{17}[\\dXx](?!\\d)");

    private QuerySanitizer() {
    }

    /** 缓存 key 用问题归一化：trim + 折叠空白 + 小写；null 归一化为空串。 */
    public static String normalize(String question) {
        if (question == null) {
            return "";
        }
        return WHITESPACE.matcher(question.trim()).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    /** sha256 裸 64 位小写 hex（对原问题，不归一化、不加前缀）。 */
    public static String hash(String question) {
        byte[] digest = sha256(question == null ? "" : question);
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte value : digest) {
            hex.append(Character.forDigit((value >> 4) & 0x0F, 16));
            hex.append(Character.forDigit(value & 0x0F, 16));
        }
        return hex.toString();
    }

    /** 质量数据/日志用脱敏预览（邮箱/手机号/身份证脱敏，空白折叠，截断 ≤200 字符）。 */
    public static String preview(String question) {
        if (question == null) {
            return "";
        }
        String masked = EMAIL.matcher(question).replaceAll("[email]");
        masked = MOBILE.matcher(masked).replaceAll("[phone]");
        masked = ID_CARD.matcher(masked).replaceAll("[id]");
        masked = CONTROLS.matcher(masked).replaceAll(" ");
        masked = WHITESPACE.matcher(masked.trim()).replaceAll(" ");
        return masked.length() <= PREVIEW_MAX_CHARS
                ? masked
                : masked.substring(0, PREVIEW_MAX_CHARS);
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 为 JDK 必备算法；不可用属于运行环境异常，不向外泄露 query
            throw new IllegalStateException("sha256 unavailable", e);
        }
    }
}
