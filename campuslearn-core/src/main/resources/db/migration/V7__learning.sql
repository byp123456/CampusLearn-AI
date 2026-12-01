-- V7：学习模块（M1.7）：选课档案 / 章节进度 / 学习记录 / 画像 outbox / 用户学习画像

CREATE TABLE learning_enrollments (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id            BIGINT UNSIGNED NOT NULL,
    course_id          BIGINT UNSIGNED NOT NULL,
    entitlement_source VARCHAR(16)     NOT NULL COMMENT 'FREE/PURCHASE（开通时权益快照）',
    source_order_id    BIGINT UNSIGNED NULL,
    total_chapters     INT UNSIGNED    NOT NULL DEFAULT 0,
    completed_chapters INT UNSIGNED    NOT NULL DEFAULT 0,
    progress_sum       INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '各章节百分比之和',
    progress_percent   TINYINT UNSIGNED NOT NULL DEFAULT 0,
    status             VARCHAR(16)     NOT NULL DEFAULT 'NOT_STARTED',
    last_chapter_id    BIGINT UNSIGNED NULL,
    last_studied_at    DATETIME(3)     NULL,
    completed_at       DATETIME(3)     NULL,
    created_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_learning_enrollments_user_course (user_id, course_id),
    KEY idx_learning_enrollments_user_status (user_id, status, last_studied_at),
    KEY idx_learning_enrollments_course (course_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='学习档案（一人一课一行）';

CREATE TABLE learning_chapter_progress (
    id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id           BIGINT UNSIGNED NOT NULL,
    course_id         BIGINT UNSIGNED NOT NULL,
    chapter_id        BIGINT UNSIGNED NOT NULL,
    progress_percent  TINYINT UNSIGNED NOT NULL DEFAULT 0,
    status            VARCHAR(16)     NOT NULL DEFAULT 'NOT_STARTED',
    last_position_sec INT UNSIGNED    NOT NULL DEFAULT 0,
    studied_seconds   BIGINT UNSIGNED NOT NULL DEFAULT 0,
    started_at        DATETIME(3)     NULL,
    completed_at      DATETIME(3)     NULL,
    last_studied_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_learning_chapter_progress_user_chapter (user_id, chapter_id),
    KEY idx_learning_chapter_progress_user_course (user_id, course_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='章节学习进度（幂等：唯一索引+单调合并）';

CREATE TABLE learning_records (
    id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id          BIGINT UNSIGNED NOT NULL,
    course_id        BIGINT UNSIGNED NOT NULL,
    chapter_id       BIGINT UNSIGNED NOT NULL,
    record_type      VARCHAR(16)     NOT NULL COMMENT 'START/PROGRESS/COMPLETE',
    progress_percent TINYINT UNSIGNED NOT NULL DEFAULT 0,
    duration_sec     INT UNSIGNED    NOT NULL DEFAULT 0,
    event_id         VARCHAR(64)     NULL,
    client_ts        DATETIME(3)     NULL,
    created_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_learning_records_event (event_id),
    KEY idx_learning_records_user_course (user_id, course_id, id),
    KEY idx_learning_records_user_time (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='学习记录（只增，eventId 去重）';

CREATE TABLE learning_signals (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     BIGINT UNSIGNED NOT NULL,
    course_id   BIGINT UNSIGNED NOT NULL,
    chapter_id  BIGINT UNSIGNED NULL,
    signal_type VARCHAR(24)     NOT NULL COMMENT 'ENROLL/CHAPTER_START/CHAPTER_PROGRESS/CHAPTER_COMPLETE/COURSE_COMPLETE',
    weight      INT UNSIGNED    NOT NULL DEFAULT 1,
    payload     JSON            NULL,
    consumed    TINYINT         NOT NULL DEFAULT 0,
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_learning_signals_consumed (consumed, id),
    KEY idx_learning_signals_user_consumed (user_id, consumed, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='学习行为画像 outbox（同事务写，事务后异步聚合）';

CREATE TABLE user_learning_profiles (
    user_id                BIGINT UNSIGNED NOT NULL,
    recent_course_ids      JSON            NULL,
    tag_weights            JSON            NULL,
    total_study_seconds    BIGINT UNSIGNED NOT NULL DEFAULT 0,
    completed_course_count INT UNSIGNED    NOT NULL DEFAULT 0,
    last_studied_at        DATETIME(3)     NULL,
    updated_at             DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='用户学习画像（M3 推荐只读）';
