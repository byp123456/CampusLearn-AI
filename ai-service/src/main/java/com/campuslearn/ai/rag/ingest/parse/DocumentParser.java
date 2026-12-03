package com.campuslearn.ai.rag.ingest.parse;

import com.campuslearn.ai.rag.ingest.FileType;
import com.campuslearn.ai.rag.ingest.IngestFailCode;
import com.campuslearn.ai.rag.ingest.IngestFailureException;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 文档解析器（D-M2-04）：PDF/Markdown/TXT 为 P0；DOCX/PPTX 经 Tika。
 *
 * <p>依赖均为 Spring AI 1.0.0-M6 官方 reader（BOM 管理，已 `dependency:get` 实测存在）：
 * <ul>
 *   <li>PDF → {@link PagePdfDocumentReader}（PDFBox 3.0.3，按页抽取文本）；</li>
 *   <li>MARKDOWN → {@link MarkdownDocumentReader}（commonmark）；</li>
 *   <li>DOCX/PPTX → {@link TikaDocumentReader}（Tika 3.0.0）；</li>
 *   <li>TXT → UTF-8 直读（去 BOM）。</li>
 * </ul>
 *
 * <p>任何解析异常/空内容统一映射 {@link IngestFailCode#PARSE_FAILED}（不可重试，需人工检查源文件）。
 */
@Component
public class DocumentParser {

    private static final String BOM = "\uFEFF";

    public ParsedDocument parse(byte[] content, FileType fileType) {
        if (content == null || content.length == 0) {
            throw parseFailed("源文件内容为空");
        }
        if (fileType == null) {
            throw parseFailed("文件类型缺失");
        }
        ParsedDocument parsed = switch (fileType) {
            case PDF -> readWith(() -> new PagePdfDocumentReader(
                    new ByteArrayResource(content), PdfDocumentReaderConfig.defaultConfig()));
            case MARKDOWN -> readMarkdown(content);
            case DOCX, PPTX -> readWith(() -> new TikaDocumentReader(new ByteArrayResource(content)));
            case TXT -> readPlainText(content);
        };
        if (parsed.text() == null || parsed.text().isBlank()) {
            throw parseFailed("文档解析结果为空（" + fileType + "）");
        }
        return parsed;
    }

    private static ParsedDocument readPlainText(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith(BOM)) {
            text = text.substring(BOM.length());
        }
        return new ParsedDocument(text, 1);
    }

    /**
     * Markdown：spring-ai MarkdownDocumentReader 按标题切段，标题文本存放在 metadata.title、
     * 正文不含标题。这里把标题回填到段首，避免 RAG chunk 丢失小节语义（[标题] + 正文）。
     */
    private static ParsedDocument readMarkdown(byte[] content) {
        List<Document> documents;
        try {
            documents = new MarkdownDocumentReader(new ByteArrayResource(content),
                    MarkdownDocumentReaderConfig.defaultConfig()).get();
        } catch (RuntimeException e) {
            throw new IngestFailureException(IngestFailCode.PARSE_FAILED, false, "文档解析失败", e);
        }
        String text = documents == null ? "" : documents.stream()
                .map(DocumentParser::withSectionTitle)
                .filter(part -> !part.isBlank())
                .collect(Collectors.joining("\n\n"));
        return new ParsedDocument(text, documents == null ? 0 : documents.size());
    }

    private static String withSectionTitle(Document document) {
        String body = document.getText() == null ? "" : document.getText().trim();
        Object titleValue = document.getMetadata().get("title");
        if (!(titleValue instanceof String title) || title.isBlank() || body.isBlank()
                || body.contains(title)) {
            return body;
        }
        return title + "\n" + body;
    }

    private static ParsedDocument readWith(DocumentReaderSupplier supplier) {
        List<Document> documents;
        try {
            documents = supplier.get().get();
        } catch (RuntimeException e) {
            throw new IngestFailureException(IngestFailCode.PARSE_FAILED, false, "文档解析失败", e);
        }
        String text = documents == null ? "" : documents.stream()
                .map(Document::getText)
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining("\n\n"));
        return new ParsedDocument(text, documents == null ? 0 : documents.size());
    }

    private static IngestFailureException parseFailed(String message) {
        return new IngestFailureException(IngestFailCode.PARSE_FAILED, false, message);
    }

    /** 让 switch 分支共享同一段 reader 执行/拼接逻辑。 */
    @FunctionalInterface
    private interface DocumentReaderSupplier {
        org.springframework.ai.document.DocumentReader get();
    }
}
