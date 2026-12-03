package com.campuslearn.ai.rag.ingest;

import java.util.Locale;

/**
 * {@code rag_documents.status} 值域（V1 {@code ck_rag_documents_status} 同值域）。
 *
 * <p>入库幂等回放需要按版本判断文档状态（A→B→A 时旧版本是否被 SUPERSEDED），
 * 与任务状态 {@link IngestStatus} 区分：一个是文档版本状态，一个是异步任务状态。
 */
public enum RagDocumentStatus {
    /** 当前生效版本（同 documentId 任一时刻至多一个 ACTIVE，检索只取该版本）。 */
    ACTIVE,
    /** 已被更新内容版本取代（旧 chunk 保留供审计，不参与检索）。 */
    SUPERSEDED,
    /** 已软删（拒绝再次入库，契约 §11.4 错误码 3001）。 */
    DELETED;

    public static RagDocumentStatus fromDb(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return RagDocumentStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
