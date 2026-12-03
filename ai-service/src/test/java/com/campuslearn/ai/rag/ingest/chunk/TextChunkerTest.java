package com.campuslearn.ai.rag.ingest.chunk;

import com.campuslearn.ai.support.RagFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 切分器单测（纯函数）：默认 800/100、空内容、长段落硬切、句子/段落边界优先、参数防御。
 */
class TextChunkerTest {

    private static final int DEFAULT_SIZE = 800;
    private static final int DEFAULT_OVERLAP = 100;

    @Test
    @DisplayName("默认 800/100：Markdown 语料切成多块，每块非空且不超过窗口大小")
    void splitsMarkdownWithDefaultSizeAndOverlap() {
        String text = RagFixtures.markdown("Java 并发", "");
        List<String> chunks = TextChunker.split(text, DEFAULT_SIZE, DEFAULT_OVERLAP);

        assertTrue(chunks.size() >= 2, "1800+ 字符语料应切成多块，实际=" + chunks.size());
        for (String chunk : chunks) {
            assertFalse(chunk.isBlank(), "chunk 不应为空白");
            assertTrue(chunk.length() <= DEFAULT_SIZE,
                    "chunk 长度应 <= 800，实际=" + chunk.length());
        }
    }

    @Test
    @DisplayName("空/null/纯空白文本 → 空列表")
    void emptyContentReturnsEmptyList() {
        assertTrue(TextChunker.split(null, 800, 100).isEmpty());
        assertTrue(TextChunker.split("", 800, 100).isEmpty());
        assertTrue(TextChunker.split("   \n\n\t  ", 800, 100).isEmpty());
    }

    @Test
    @DisplayName("超长无边界段落 → 按窗口硬切（不会死循环/丢内容）")
    void longParagraphIsHardCut() {
        String text = "x".repeat(2000);
        List<String> chunks = TextChunker.split(text, 800, 100);

        assertEquals(3, chunks.size(), "2000 字符按 800/100 应切 3 块，实际=" + chunks.size());
        assertEquals(800, chunks.get(0).length());
        assertEquals(800, chunks.get(1).length());
        assertEquals(600, chunks.get(2).length());
        assertEquals(text, chunks.get(0) + chunks.get(1).substring(100) + chunks.get(2).substring(100),
                "硬切时重叠区应一致（推进不丢字符）");
    }

    @Test
    @DisplayName("句子边界优先：中文语料除末块外均以句号等终止符结尾")
    void sentenceBoundaryPreferred() {
        StringBuilder builder = new StringBuilder();
        for (int i = 1; i <= 80; i++) {
            builder.append("这是第").append(i).append("个句子。");
        }
        List<String> chunks = TextChunker.split(builder.toString(), 100, 20);

        assertTrue(chunks.size() >= 5, "应切成多块，实际=" + chunks.size());
        for (int i = 0; i < chunks.size() - 1; i++) {
            String chunk = chunks.get(i);
            assertTrue(chunk.length() <= 100);
            assertTrue(chunk.endsWith("。"), "非末块应以句子边界结尾，实际块尾="
                    + chunk.substring(Math.max(0, chunk.length() - 8)));
        }
    }

    @Test
    @DisplayName("段落边界优先：段落间隔空行处切分（非末块以段落句号结尾）")
    void paragraphBoundaryPreferred() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            builder.append("第").append(i).append("段说明文字。")
                    .append("这一段落用于验证切分器优先在空行处断开，而不是句中硬切。")
                    .append("段落长度适中，控制在两百字符以内。\n\n");
        }
        List<String> chunks = TextChunker.split(builder.toString(), 120, 20);

        assertTrue(chunks.size() >= 3, "应切成多块，实际=" + chunks.size());
        for (int i = 0; i < chunks.size() - 1; i++) {
            assertTrue(chunks.get(i).endsWith("。"),
                    "非末块应停在段落/句子边界，实际块尾=" + chunks.get(i).substring(
                            Math.max(0, chunks.get(i).length() - 8)));
        }
    }

    @Test
    @DisplayName("CRLF 归一化：Windows 换行不影响切分与内容")
    void normalizesCrlf() {
        String text = "第一段内容。\r\n\r\n第二段内容。\r\n";
        List<String> chunks = TextChunker.split(text, 100, 10);
        assertEquals(1, chunks.size());
        assertFalse(chunks.get(0).contains("\r"));
        assertTrue(chunks.get(0).contains("第一段内容。"));
    }

    @Test
    @DisplayName("非法参数防御：size<=0 / overlap<0 / overlap>=size")
    void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> TextChunker.split("abc", 0, 0));
        assertThrows(IllegalArgumentException.class, () -> TextChunker.split("abc", 100, -1));
        assertThrows(IllegalArgumentException.class, () -> TextChunker.split("abc", 100, 100));
        assertThrows(IllegalArgumentException.class, () -> TextChunker.split("abc", 100, 101));
    }
}
