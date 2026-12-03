-- =============================================================================
-- V1__rag_schema.sql — M2 T2.2 RAG 基础模式（PostgreSQL 18.7 + pgvector 0.8.7）
-- 依据：docs/spec/M2-ai-chat.md v0.2 §6（G1 已批准，2026-12-02）
-- 说明：
--   1) Flyway 在 ai-service 独立 PG 库（campuslearn_ai / campuslearn_ai_test）执行；
--      RED-02：与业务 MySQL 完全隔离，ai-service 不连业务 MySQL（RED-03）。
--   2) 顶部 CREATE EXTENSION 为幂等兜底；两库已预装 vector 0.8.7（docs/00-environment.md §2.3）。
--   3) embedding 维度 1024 与 DashScope text-embedding-v3 一致（D-M2-01）。
--   4) HNSW 索引使用 vector_cosine_ops；检索时使用 hnsw.ef_search（默认 40，可配）。
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS vector;

-- -----------------------------------------------------------------------------
-- §6.1 rag_documents：文档级元数据，document_id + content_hash 幂等，version 版本化
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rag_documents (
    id           BIGSERIAL     PRIMARY KEY,
    document_id  BIGINT        NOT NULL,
    file_id      BIGINT,
    course_id    BIGINT        NOT NULL,
    title        VARCHAR(255)  NOT NULL,
    source_url   VARCHAR(1024),
    content_hash CHAR(64)      NOT NULL,
    version      INT           NOT NULL,
    status       VARCHAR(16)   NOT NULL,
    chunk_count  INT           NOT NULL DEFAULT 0,
    created_at   TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_rag_documents_document_version UNIQUE (document_id, version),
    CONSTRAINT ck_rag_documents_status CHECK (status IN ('ACTIVE', 'SUPERSEDED', 'DELETED')),
    CONSTRAINT ck_rag_documents_version CHECK (version >= 1),
    CONSTRAINT ck_rag_documents_chunk_count CHECK (chunk_count >= 0)
);

COMMENT ON TABLE rag_documents IS 'RAG 文档元数据（一个 document_id 可有多个版本，检索只取 ACTIVE）';
COMMENT ON COLUMN rag_documents.content_hash IS '内容 sha256 小写 hex（幂等键；与 document_id 组合判定是否新增版本）';
COMMENT ON COLUMN rag_documents.status IS 'ACTIVE / SUPERSEDED / DELETED';

CREATE INDEX IF NOT EXISTS idx_rag_documents_course_status
    ON rag_documents (course_id, status);
CREATE INDEX IF NOT EXISTS idx_rag_documents_content_hash
    ON rag_documents (content_hash);

-- -----------------------------------------------------------------------------
-- §6.2 rag_chunks：chunk 文本 + JSONB 元数据 + pgvector(1024) embedding
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rag_chunks (
    id              BIGSERIAL     PRIMARY KEY,
    rag_document_id BIGINT        NOT NULL,
    course_id       BIGINT        NOT NULL,
    chunk_no        INT           NOT NULL,
    content         TEXT          NOT NULL,
    metadata        JSONB         NOT NULL DEFAULT '{}'::jsonb,
    embedding       vector(1024),
    created_at      TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_rag_chunks_document
        FOREIGN KEY (rag_document_id) REFERENCES rag_documents (id) ON DELETE CASCADE,
    CONSTRAINT uk_rag_chunks_document_chunk UNIQUE (rag_document_id, chunk_no),
    CONSTRAINT ck_rag_chunks_chunk_no CHECK (chunk_no >= 0)
);

COMMENT ON TABLE rag_chunks IS 'RAG 文档切分块（citations 来源；embedding 由 text-embedding-v3 生成，1024 维）';
COMMENT ON COLUMN rag_chunks.metadata IS 'citations 元数据：{documentId, fileId, title, page?, heading?}';

CREATE INDEX IF NOT EXISTS idx_rag_chunks_course_id
    ON rag_chunks (course_id);
-- HNSW 余弦索引：ORDER BY embedding <=> :query 检索使用；hnsw.ef_search 会话参数默认 40
CREATE INDEX IF NOT EXISTS idx_rag_chunks_embedding_hnsw
    ON rag_chunks USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

-- -----------------------------------------------------------------------------
-- §6.3 ingest_tasks：文档入库异步任务状态（失败码/可重试标记）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ingest_tasks (
    task_id       VARCHAR(40)   PRIMARY KEY,
    document_id   BIGINT        NOT NULL,
    course_id     BIGINT        NOT NULL,
    status        VARCHAR(16)   NOT NULL,
    fail_code     VARCHAR(32),
    chunk_count   INT           NOT NULL DEFAULT 0,
    retryable     BOOLEAN       NOT NULL DEFAULT FALSE,
    version       INT           NOT NULL DEFAULT 1,
    error_message VARCHAR(500),
    created_at    TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_ingest_tasks_status CHECK (status IN ('PROCESSING', 'SUCCESS', 'FAILED')),
    CONSTRAINT ck_ingest_tasks_fail_code CHECK (fail_code IS NULL OR fail_code IN
        ('PARSE_FAILED', 'EMBEDDING_FAILED', 'TIMEOUT', 'STORAGE_FAILED')),
    CONSTRAINT ck_ingest_tasks_version CHECK (version >= 1),
    CONSTRAINT ck_ingest_tasks_chunk_count CHECK (chunk_count >= 0)
);

COMMENT ON TABLE ingest_tasks IS 'RAG 入库异步任务；error_message 必须脱敏、不含堆栈/密钥';
COMMENT ON COLUMN ingest_tasks.retryable IS 'FAILED 时是否可重试（TIMEOUT/EMBEDDING_FAILED 等）';

CREATE INDEX IF NOT EXISTS idx_ingest_tasks_document_id
    ON ingest_tasks (document_id);
CREATE INDEX IF NOT EXISTS idx_ingest_tasks_course_id
    ON ingest_tasks (course_id);
CREATE INDEX IF NOT EXISTS idx_ingest_tasks_status_created_at
    ON ingest_tasks (status, created_at);

-- -----------------------------------------------------------------------------
-- §6.4 faq_entries：低置信兜底 FAQ 最小版（course_id NULL = 全局）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS faq_entries (
    id         BIGSERIAL     PRIMARY KEY,
    course_id  BIGINT,
    question   VARCHAR(500)  NOT NULL,
    answer     VARCHAR(2000) NOT NULL,
    enabled    BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE faq_entries IS '低置信兜底 FAQ；course_id 为空表示全局 FAQ';

CREATE INDEX IF NOT EXISTS idx_faq_entries_course_enabled
    ON faq_entries (course_id, enabled);

-- -----------------------------------------------------------------------------
-- §6.5 low_confidence_queries：低置信质量数据（query 截断/脱敏，不含明文长 query）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS low_confidence_queries (
    id             BIGSERIAL     PRIMARY KEY,
    trace_id       VARCHAR(64)   NOT NULL,
    user_id        BIGINT,
    course_id      BIGINT,
    query_hash     CHAR(64)      NOT NULL,
    query_preview  VARCHAR(200),
    top_similarity DECIMAL(5,4),
    fallback_type  VARCHAR(16)   NOT NULL,
    created_at     TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_low_confidence_queries_similarity CHECK
        (top_similarity IS NULL OR (top_similarity >= -1.0000 AND top_similarity <= 1.0000))
);

COMMENT ON TABLE low_confidence_queries IS '低置信 query 质量数据（ADMIN-02 P1 数据准备）；query_preview 截断 ≤200 字符';
COMMENT ON COLUMN low_confidence_queries.fallback_type IS 'FAQ / AI_BUSY / HOT_COURSE / NONE / OLLAMA';

CREATE INDEX IF NOT EXISTS idx_low_confidence_queries_created_at
    ON low_confidence_queries (created_at);
CREATE INDEX IF NOT EXISTS idx_low_confidence_queries_course_created_at
    ON low_confidence_queries (course_id, created_at);
