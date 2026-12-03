package com.campuslearn.ai.support;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * 测试用 PDF 生成器（PDFBox 为 spring-ai-pdf-document-reader 传递依赖，无需额外组件）。
 *
 * <p>用代码生成小 PDF 而非提交二进制 fixture，保证内容可审计、避免仓库二进制。
 */
public final class PdfFixtures {

    private PdfFixtures() {
    }

    public static byte[] samplePdf(String... lines) throws IOException {
        if (lines == null || lines.length == 0) {
            throw new IllegalArgumentException("PDF 至少需要一行文本");
        }
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.setLeading(16f);
                content.newLineAtOffset(50, 700);
                for (String line : lines) {
                    content.showText(line);
                    content.newLine();
                }
                content.endText();
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }
}
