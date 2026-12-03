-- =============================================================================
-- V2__ingest_task_idempotency.sql — M2 T2.4 入库任务幂等键与请求快照（PostgreSQL）
-- 依据：docs/spec/M2-ai-chat.md v0.2 §6.3、Implements.md v1.4 §11.4/§11.5、AC-M2-03
-- 说明：
--   1) 仅“加列/加索引”，不删改 V1 已批准字段（M2 Spec §6.3 字段全部保留）。
--   2) 幂等键 documentId+contentHash 必须能在 ingest_tasks 上收敛到同一任务：
--      同 hash 并发登记时由 uk_ingest_tasks_document_hash 唯一裁决，冲突方回查返回原 taskId。
--      使用部分唯一索引（WHERE content_hash IS NOT NULL）兼容 V2 之前的存量任务行。
--   3) 其余列为异步任务的请求快照：后台线程/重启后无需依赖入参即可定位下载与解析所需信息，
--      避免“任务已登记但上下文丢失”的半状态。
--   4) 不新增表、不修改 ENUM/CHECK 语义；写作用域仅 ai-service。
-- =============================================================================

ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS file_id       BIGINT;
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS file_type     VARCHAR(16);
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS source_url    VARCHAR(1024);
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS title         VARCHAR(255);
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS content_hash  CHAR(64);
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS chunk_size    INT;
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS chunk_overlap INT;
ALTER TABLE ingest_tasks ADD COLUMN IF NOT EXISTS trace_id      VARCHAR(64);

COMMENT ON COLUMN ingest_tasks.content_hash IS '入库幂等键（裸 64 位小写 hex，与 rag_documents.content_hash 同格式）';
COMMENT ON COLUMN ingest_tasks.file_type IS 'PDF/MARKDOWN/DOCX/PPTX/TXT（Implements.md §17.5 白名单）';
COMMENT ON COLUMN ingest_tasks.chunk_size IS '本次任务切分大小（登记时解析默认值，异步执行快照）';

-- 同 documentId+contentHash 只能有一个任务（严格幂等，AC-M2-03）
CREATE UNIQUE INDEX IF NOT EXISTS uk_ingest_tasks_document_hash
    ON ingest_tasks (document_id, content_hash)
    WHERE content_hash IS NOT NULL;

-- 幂等重放/版本排障：按文档查历史任务
CREATE INDEX IF NOT EXISTS idx_ingest_tasks_document_version
    ON ingest_tasks (document_id, version);
