-- V2：课程域（M1）
CREATE TABLE courses (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    title         VARCHAR(128)    NOT NULL,
    description   TEXT            NULL,
    cover_url     VARCHAR(512)    NULL,
    teacher_id    BIGINT UNSIGNED NOT NULL,
    category      VARCHAR(32)     NOT NULL,
    major         VARCHAR(64)     NULL,
    tags          JSON            NULL,
    difficulty    VARCHAR(16)     NOT NULL,
    price_cent    INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '单位：分',
    student_count INT UNSIGNED    NOT NULL DEFAULT 0,
    status        VARCHAR(16)     NOT NULL DEFAULT 'DRAFT',
    version       INT             NOT NULL DEFAULT 0,
    created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_courses_status_category_major (status, category, major),
    KEY idx_courses_teacher (teacher_id),
    KEY idx_courses_status_hot (status, student_count),
    KEY idx_courses_created_at (created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='课程';

CREATE TABLE course_chapters (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    course_id  BIGINT UNSIGNED NOT NULL,
    title      VARCHAR(128)    NOT NULL,
    sort_order INT             NOT NULL DEFAULT 0,
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_chapters_course_sort (course_id, sort_order)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='课程章节';
