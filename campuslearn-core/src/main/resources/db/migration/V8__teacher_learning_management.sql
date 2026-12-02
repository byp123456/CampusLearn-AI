-- V8：教师学习管理（章节管理/免费试看/视频/学习人数校准/文档试看）
ALTER TABLE course_chapters
    ADD COLUMN video_url    VARCHAR(1024) NULL COMMENT '课时视频（OSS 公网 URL）' AFTER sort_order,
    ADD COLUMN free_preview TINYINT       NOT NULL DEFAULT 0 COMMENT '是否免费试看' AFTER video_url,
    ADD COLUMN deleted      TINYINT       NOT NULL DEFAULT 0 COMMENT '软删除标记' AFTER free_preview,
    ADD COLUMN deleted_at   DATETIME(3)   NULL COMMENT '软删除时间' AFTER deleted;

ALTER TABLE course_documents
    ADD COLUMN free_preview TINYINT NOT NULL DEFAULT 0 COMMENT '是否免费试看' AFTER sort_order;

-- 校准课程学习人数 = 实际学习档案数（此前为种子静态值）
UPDATE courses c
SET c.student_count = (SELECT COUNT(*) FROM learning_enrollments e WHERE e.course_id = c.id);
