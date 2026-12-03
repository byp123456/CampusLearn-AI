package com.campuslearn.ai.rag.ingest.parse;

/**
 * 解析结果。
 *
 * @param text     纯文本（已按 reader 分段后用空行拼接，供切分器使用）
 * @param segments 原始 reader 段数（PDF 页数 / Markdown 章节数 / Tika 段数；仅日志排障用）
 */
public record ParsedDocument(String text, int segments) {
}
