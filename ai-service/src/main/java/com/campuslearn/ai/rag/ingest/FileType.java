package com.campuslearn.ai.rag.ingest;

/**
 * 支持入库的文件类型（契约 {@code Implements.md} v1.4 §11.4 / §17.5 白名单，D-M2-04）。
 *
 * <p>PDF/Markdown/TXT 为 P0 必做；DOCX/PPTX 经 Tika 解析（spring-ai-tika-document-reader 1.0.0-M6）。
 * JSON 中仅接受与枚举名一致的大写值，非法值由 Jackson 抛 {@code HttpMessageNotReadableException}
 * → 统一渲染 {@code 1001}。
 */
public enum FileType {
    PDF,
    MARKDOWN,
    DOCX,
    PPTX,
    TXT
}
