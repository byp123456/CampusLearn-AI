-- V6：文件存储、课程预览文档、用户密码变更时间（M1.6）
ALTER TABLE users
    ADD COLUMN password_changed_at DATETIME(3) NULL COMMENT '密码最后变更时间' AFTER password_hash;

CREATE TABLE files (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    file_key      VARCHAR(255)    NOT NULL COMMENT 'OSS 对象 key：yy/MM/dd/uuid.ext',
    url           VARCHAR(1024)   NOT NULL COMMENT '公开访问 URL（HTTPS）',
    original_name VARCHAR(255)    NOT NULL,
    content_type  VARCHAR(128)    NOT NULL,
    size_bytes    BIGINT UNSIGNED NOT NULL,
    biz_type      VARCHAR(32)     NOT NULL COMMENT 'AVATAR/COURSE_COVER/COURSE_DOC',
    uploader_id   BIGINT UNSIGNED NOT NULL,
    sha256        CHAR(64)        NULL,
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_files_file_key (file_key),
    KEY idx_files_uploader (uploader_id),
    KEY idx_files_biz (biz_type, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='文件元数据（对象存储）';

CREATE TABLE course_documents (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    course_id   BIGINT UNSIGNED NOT NULL,
    file_id     BIGINT UNSIGNED NOT NULL,
    title       VARCHAR(128)    NOT NULL,
    sort_order  INT             NOT NULL DEFAULT 0,
    uploader_id BIGINT UNSIGNED NOT NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_course_doc_file (course_id, file_id),
    KEY idx_course_docs_course (course_id, sort_order, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='课程预览文档（M2 RAG 复用）';
