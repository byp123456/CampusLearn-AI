package com.campuslearn.ai.rag.ingest;

/**
 * 入库失败码（契约 {@code Implements.md} §11.5；与 V1 迁移 {@code ck_ingest_tasks_fail_code}
 * CHECK 约束逐字一致，禁止新增值——错误码/枚举只加不删）。
 */
public enum IngestFailCode {
    /** 下载内容无法解析（坏 PDF/非法编码/空内容/超 chunk 上限/源地址被拒绝等不可重试输入问题）。 */
    PARSE_FAILED,
    /** embedding 连续失败（已按批重试 2 次仍失败，可重试）。 */
    EMBEDDING_FAILED,
    /** 下载/读取超时（可重试）。 */
    TIMEOUT,
    /** 存储/网络层失败（下载 5xx、连接失败、DB 写入失败等；retryable 由具体异常决定）。 */
    STORAGE_FAILED
}
