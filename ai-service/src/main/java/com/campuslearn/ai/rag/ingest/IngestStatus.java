package com.campuslearn.ai.rag.ingest;

import java.util.Locale;

/**
 * 入库任务状态（契约 {@code Implements.md} §11.5 / 库表 CHECK 约束同值域）。
 */
public enum IngestStatus {
    PROCESSING,
    SUCCESS,
    FAILED;

    public static IngestStatus fromDb(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return IngestStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    /** 是否终态（终态不再被后台线程变更；可重试 FAILED 由登记侧显式重置）。 */
    public boolean isTerminal() {
        return this != PROCESSING;
    }
}
