package com.campuslearn.ai.rag.ingest.chunk;

import java.util.ArrayList;
import java.util.List;

/**
 * 纯函数文本切分器（T2.4：默认 800/overlap 100，可配；不依赖 Spring/DB，便于单测）。
 *
 * <p>切分策略：滑动窗口 {@code size}，优先在窗口尾部回退寻找**段落边界**（空行），
 * 其次句子边界（中文 。！？；/英文 .!? 且后接空白），再其次换行/空白，最后才硬切。
 * 为保证推进，每次回退位置不早于 {@code start + max(overlap + 1, size / 4)}，
 * 下一块起点为 {@code end - overlap}，因此不会死循环、也不会产生小于 1/4 窗口的碎块。
 *
 * <p>纯函数契约：无状态、无 IO、对相同入参返回相同结果；{@code null}/空串 → 空列表。
 */
public final class TextChunker {

    private static final String PARAGRAPH_BREAK = "\n\n";

    private TextChunker() {
    }

    /**
     * @param text    原始文本（可为 null）
     * @param size    窗口大小（字符数），必须 &gt; 0
     * @param overlap 重叠大小（字符数），必须 &gt;= 0 且 &lt; size（调用方负责 1001 校验）
     * @return 非空文本块列表（已 trim，不含纯空白块）
     */
    public static List<String> split(String text, int size, int overlap) {
        if (size <= 0) {
            throw new IllegalArgumentException("size 必须大于 0");
        }
        if (overlap < 0 || overlap >= size) {
            throw new IllegalArgumentException("overlap 必须 >= 0 且小于 size");
        }
        if (text == null) {
            return List.of();
        }
        String normalized = normalize(text);
        int length = normalized.length();
        if (length == 0) {
            return List.of();
        }

        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < length) {
            int end = Math.min(start + size, length);
            if (end < length) {
                int minEnd = start + Math.max(overlap + 1, size / 4);
                minEnd = Math.min(minEnd, end);
                int boundary = findBoundary(normalized, start, minEnd, end);
                if (boundary > start && boundary <= end) {
                    end = boundary;
                }
            }
            String chunk = normalized.substring(start, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            if (end >= length) {
                break;
            }
            int nextStart = end - overlap;
            if (nextStart <= start) {
                nextStart = end;
            }
            start = nextStart;
        }
        return chunks;
    }

    /**
     * 在 [minEnd, end) 内向 start 方向寻找最靠后的边界；找不到返回 end（硬切）。
     */
    private static int findBoundary(String text, int start, int minEnd, int end) {
        // 1) 段落边界（空行）：优先级最高
        int paragraph = lastIndexOf(text, PARAGRAPH_BREAK, minEnd, end);
        if (paragraph >= 0) {
            return paragraph + PARAGRAPH_BREAK.length();
        }
        // 2) 句子边界：中文标点无条件；英文标点要求后接空白/换行/结束，避免切在 3.14 / v1.2
        for (int i = end - 1; i >= minEnd; i--) {
            char c = text.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；') {
                return i + 1;
            }
            if (c == '.' || c == '!' || c == '?' || c == ';') {
                int next = i + 1;
                if (next >= text.length() || Character.isWhitespace(text.charAt(next))) {
                    return i + 1;
                }
            }
        }
        // 3) 换行边界
        for (int i = end - 1; i >= minEnd; i--) {
            if (text.charAt(i) == '\n') {
                return i + 1;
            }
        }
        // 4) 任意空白边界
        for (int i = end - 1; i >= minEnd; i--) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i + 1;
            }
        }
        // 5) 无边界 → 硬切
        return end;
    }

    private static int lastIndexOf(String text, String needle, int fromInclusive, int toExclusive) {
        int last = text.lastIndexOf(needle, toExclusive - needle.length());
        return last >= fromInclusive ? last : -1;
    }

    private static String normalize(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        return normalized.trim();
    }
}
