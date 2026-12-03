-- =============================================================================
-- V10__rag_admin.sql — M2 T2.11 RAG 管理（业务库 course_documents 扩展 + 软删）
-- 依据：Implements.md v1.4 §8.1–§8.5 / §11.4–§11.7、docs/spec/M2-ai-chat.md §7.1/§8.1
-- 说明：
--   1) 复用 M1.6 已存在的 course_documents（M2 RAG 知识库直接复用该业务文档表，
--      内部契约 §11.4 documentId 即 course_documents.id）；仅“加列/加索引”，不删改既有列。
--   2) RAG 元数据列最小化：file_type/content_hash/ingest_task_id 是内部入库接口的必填输入/快照；
--      status 为 RAG 入库/生命周期状态（NOT_INGESTED 供 M1.6 存量文档，语义“未入 RAG 知识库”）。
--   3) deleted/deleted_at：RAG 管理删除采用业务软删（§8.4），避免破坏“删除后仍可按 documentId
--      触发向量清理/审计”的链路；M1.6 预览文档删除接口仍为物理删除（当前实现不变）。
--   4) 索引：列表按 course_id + deleted + id 分页；teacher 跨课程列表会 in(course_id)。
-- =============================================================================

ALTER TABLE course_documents
    ADD COLUMN file_type      VARCHAR(16) NULL DEFAULT NULL
        COMMENT 'RAG 文件类型：PDF/MARKDOWN/DOCX/PPTX/TXT（M1.6 存量文档为 NULL）' AFTER free_preview,
    ADD COLUMN content_hash   CHAR(64)    NULL DEFAULT NULL
        COMMENT 'RAG 内容 sha256 裸 64 位小写 hex（幂等/版本键，§11.4）' AFTER file_type,
    ADD COLUMN ingest_task_id VARCHAR(40) NULL DEFAULT NULL
        COMMENT '最近一次 RAG 入库任务 ID（§11.5；任务状态按此补齐）' AFTER content_hash,
    ADD COLUMN rag_status     VARCHAR(16) NOT NULL DEFAULT 'NOT_INGESTED'
        COMMENT 'RAG 状态：NOT_INGESTED/PENDING/PROCESSING/SUCCESS/FAILED/DELETED' AFTER ingest_task_id,
    ADD COLUMN deleted        TINYINT     NOT NULL DEFAULT 0
        COMMENT '软删除标记（M2 RAG 管理；0=未删）' AFTER rag_status,
    ADD COLUMN deleted_at     DATETIME(3) NULL DEFAULT NULL
        COMMENT '软删除时间' AFTER deleted;

CREATE INDEX idx_course_docs_course_deleted
    ON course_documents (course_id, deleted, id);

CREATE INDEX idx_course_docs_rag_status
    ON course_documents (rag_status, id);

CREATE INDEX idx_course_docs_file_url_lookup
    ON course_documents (file_id, deleted);
