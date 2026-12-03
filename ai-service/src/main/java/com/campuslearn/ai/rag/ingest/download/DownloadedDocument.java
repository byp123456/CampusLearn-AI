package com.campuslearn.ai.rag.ingest.download;

/**
 * 下载结果（原始字节 + 可选 Content-Type）。
 *
 * @param content     文档原始字节（≤ {@code app.ai.rag.ingest.max-file-bytes}）
 * @param contentType 响应 Content-Type（可为 null；仅日志/排障用，不参与类型判定）
 */
public record DownloadedDocument(byte[] content, String contentType) {
}
