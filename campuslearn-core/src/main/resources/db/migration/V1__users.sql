-- V1：用户域（M1）
-- 物理表名用复数：`order`/`user` 等是 MySQL 关键字或易冲突，见 docs/decisions.md D-M1-11
CREATE TABLE users (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username      VARCHAR(32)     NOT NULL,
    email         VARCHAR(128)    NOT NULL,
    password_hash VARCHAR(100)    NOT NULL COMMENT 'BCrypt，禁止明文',
    nickname      VARCHAR(32)     NOT NULL,
    avatar_url    VARCHAR(512)    NULL,
    phone         VARCHAR(20)     NULL COMMENT '仅存脱敏值（D-M1-04）',
    role          VARCHAR(16)     NOT NULL DEFAULT 'STUDENT',
    major         VARCHAR(64)     NULL,
    interest_tags JSON            NULL COMMENT '≤10，归一化小写',
    status        VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE',
    version       INT             NOT NULL DEFAULT 0,
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username),
    UNIQUE KEY uk_users_email (email),
    KEY idx_users_role_status (role, status),
    KEY idx_users_created_at (created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='用户';
