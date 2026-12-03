-- =============================================================================
-- V3__rag_course_status.sql — M2 T2.5 课程上架状态（检索过滤口径，§11.7.2）
-- 依据：Implements.md v1.4 §11.7.2（课程上下架状态同步）、docs/spec/M2-ai-chat.md v0.2 §8.1(5)
-- 说明：
--   1) ai-service 只保存检索过滤所需的课程上架标记（不持有业务课程主数据；RED-03/§3.2）。
--   2) T2.5 仅建表 + 检索过滤生效；写入接口 POST /internal/v1/rag/course-status 由 T2.11 实现。
--   3) **默认无记录视为上架**：检索 SQL 使用 LEFT JOIN + COALESCE(s.on_shelf, TRUE)，
--      因此存量课程无需回填；下行由业务侧事务提交后同步（T+5min SLO，§17.4）。
--   4) 幂等/LWW：course_id 主键，同状态重复/乱序写入以最后一次为准（T2.11 upsert）。
-- =============================================================================

CREATE TABLE IF NOT EXISTS rag_course_status (
    course_id  BIGINT       PRIMARY KEY,
    on_shelf   BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE rag_course_status IS 'RAG 检索课程上架标记（无记录默认上架；LEFT JOIN + COALESCE 过滤）';
COMMENT ON COLUMN rag_course_status.on_shelf IS 'true 上架 / false 下架；false 生效后检索不再返回该课程 chunk（T+5min SLO）';
COMMENT ON COLUMN rag_course_status.updated_at IS '最后同步时间（业务侧课程状态变更事务提交后调用，LWW）';
