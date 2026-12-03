package com.campuslearn.ai.rag.ingest.parse;

import com.campuslearn.ai.rag.ingest.FileType;
import com.campuslearn.ai.rag.ingest.IngestFailCode;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import com.campuslearn.ai.support.PdfFixtures;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.4 文档解析单测：Markdown/TXT（P0）+ 测试资源 PDF（PDFBox 代码生成）+ DOCX（Tika 分支）。
 *
 * <p>不依赖外网/OSS；PDF 由 {@link PdfFixtures} 生成，DOCX 由 POI（Tika 传递依赖）生成。
 */
class DocumentParserTest {

    private final DocumentParser parser = new DocumentParser();

    @Test
    @DisplayName("PDF：解析 PDFBox 生成的小 PDF，文本可被抽取")
    void parsesGeneratedPdf() throws IOException {
        byte[] pdf = PdfFixtures.samplePdf(
                "CampusLearn RAG PDF sample document.",
                "Embedding dimension is 1024.",
                "This page is used by T2.4 parser unit test.");

        ParsedDocument parsed = parser.parse(pdf, FileType.PDF);

        assertTrue(parsed.text().contains("CampusLearn"), "PDF 文本应包含 CampusLearn，实际=" + parsed.text());
        assertTrue(parsed.text().contains("1024"), "PDF 文本应包含 1024");
        assertEquals(1, parsed.segments(), "单页 PDF 应为 1 个 reader 段");
    }

    @Test
    @DisplayName("Markdown：解析标题与正文（commonmark reader）")
    void parsesMarkdown() {
        String markdown = "# Java 并发\n\n## 线程池\n\n线程池可以复用线程，降低创建开销。\n\n"
                + "## 虚拟线程\n\nJava 21 虚拟线程适合 IO 密集型任务。\n";
        ParsedDocument parsed = parser.parse(markdown.getBytes(StandardCharsets.UTF_8), FileType.MARKDOWN);

        assertTrue(parsed.text().contains("线程池可以复用线程"), "Markdown 正文应被抽取，实际=" + parsed.text());
        assertTrue(parsed.text().contains("虚拟线程"), "小节标题应回填到段首，实际=" + parsed.text());
        assertTrue(parsed.text().contains("Java 21"));
        assertTrue(parsed.segments() >= 2, "按标题切段应产生多段，实际=" + parsed.segments());
        assertFalse(parsed.text().isBlank());
    }

    @Test
    @DisplayName("TXT：UTF-8 直读并去 BOM")
    void parsesPlainTextWithBom() {
        String text = "\uFEFFCampusLearn 纯文本笔记：RAG 入库需要解析、切分、embedding。\n第二段。";
        ParsedDocument parsed = parser.parse(text.getBytes(StandardCharsets.UTF_8), FileType.TXT);

        assertTrue(parsed.text().startsWith("CampusLearn"), "BOM 应被去除，实际=" + parsed.text());
        assertTrue(parsed.text().contains("第二段"));
    }

    @Test
    @DisplayName("DOCX：Tika 解析（DOCX/PPTX 走 Tika，D-M2-04）")
    void parsesDocxViaTika() throws IOException {
        byte[] docx = sampleDocx("CampusLearn DOCX 文档：知识库入库支持 DOCX 与 PPTX 解析。");
        ParsedDocument parsed = parser.parse(docx, FileType.DOCX);

        assertTrue(parsed.text().contains("CampusLearn"), "DOCX 文本应包含 CampusLearn，实际=" + parsed.text());
        assertTrue(parsed.text().contains("DOCX"));
    }

    @Test
    @DisplayName("坏 PDF → PARSE_FAILED 不可重试（不抛裸异常）")
    void corruptPdfMapsToParseFailed() {
        IngestFailureException exception = assertThrows(IngestFailureException.class,
                () -> parser.parse("this is definitely not a pdf".getBytes(StandardCharsets.UTF_8), FileType.PDF));
        assertEquals(IngestFailCode.PARSE_FAILED, exception.failCode());
        assertFalse(exception.retryable());
    }

    @Test
    @DisplayName("空字节/纯空白 TXT/空类型 → PARSE_FAILED")
    void emptyOrBlankContentMapsToParseFailed() {
        IngestFailureException empty = assertThrows(IngestFailureException.class,
                () -> parser.parse(new byte[0], FileType.MARKDOWN));
        assertEquals(IngestFailCode.PARSE_FAILED, empty.failCode());

        IngestFailureException blank = assertThrows(IngestFailureException.class,
                () -> parser.parse("   \n\n\t ".getBytes(StandardCharsets.UTF_8), FileType.TXT));
        assertEquals(IngestFailCode.PARSE_FAILED, blank.failCode());

        IngestFailureException noType = assertThrows(IngestFailureException.class,
                () -> parser.parse("content".getBytes(StandardCharsets.UTF_8), null));
        assertEquals(IngestFailCode.PARSE_FAILED, noType.failCode());
    }

    private static byte[] sampleDocx(String text) throws IOException {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFParagraph paragraph = document.createParagraph();
            XWPFRun run = paragraph.createRun();
            run.setText(text);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.write(output);
            return output.toByteArray();
        }
    }
}



