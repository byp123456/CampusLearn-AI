-- =============================================================================
-- V11__rag_document_reingest.sql — M2 G5 MAJ-02 修复：删除后重新入库使用新业务文档行
-- 依据：docs/reviews/M2-review.md §1.2 M2-MAJ-02；Implements.md §8.1–§8.4 / §11.4（documentId 幂等键）
--
-- 背景：
--   V6 的 uk_course_doc_file(course_id, file_id) 让“同一课程+同一文件”只能有一行；
--   原 prepareIngest 对软删行做“复活”并复用 documentId。但 ai-service 对已存在 DELETED
--   版本的 documentId 一律以 3001 拒绝登记（RagIngestRegistrar），导致删除后永久无法重入。
--   G5 修复方案：软删后再次入库时新建一行 course_documents（新 documentId），旧行保留
--   DELETED 供审计/向量清理追溯；未删行仍幂等复用（重复入库同文件不新增行）。
--
-- 迁移语义：
--   1) 去掉“课程+文件”全表唯一约束，改为“仅未删行唯一”的生成列唯一索引：
--      active_file_id = IF(deleted = 0, file_id, NULL)，
--      UNIQUE(course_id, active_file_id) 在 active_file_id 为 NULL（软删行）时不冲突，
--      MySQL 唯一索引允许多个 NULL，因此历史可保留任意多条 DELETED 行；
--      同一课程+文件仍至多一条未删文档，M1.6 CourseDocumentService.add 的重复校验语义不变。
--   2) 新增 (course_id, file_id) 普通索引覆盖“按课程+文件查最新行”（prepareIngest /
--      幂等复用路径 WHERE course_id=? AND file_id=? ORDER BY deleted ASC, id DESC LIMIT 1）。
--   3) 只加不删：不修改已执行的 V6/V10 迁移。
-- =============================================================================

ALTER TABLE course_documents
    DROP INDEX uk_course_doc_file;

ALTER TABLE course_documents
    ADD COLUMN active_file_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (IF(deleted = 0, file_id, NULL)) STORED
        COMMENT '生成列：仅未软删行为 file_id，软删行为 NULL（供 (course_id, active_file_id) 仅未删行唯一约束）'
        AFTER file_id,
    ADD UNIQUE KEY uk_course_doc_active_file (course_id, active_file_id),
    ADD KEY idx_course_docs_course_file (course_id, file_id);
