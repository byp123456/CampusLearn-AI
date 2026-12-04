-- =============================================================================
-- V12__recommend_events.sql — M3 T3.5 推荐埋点事件表（REC-04 / D-M3-05）
-- 依据：docs/spec/M3-recommend.md §5.1；Implements.md v1.5 §7.2
--
-- 语义：
--   1) eventId 客户端生成，UNIQUE 唯一索引保证幂等（重复事件 INSERT IGNORE 丢弃）；
--   2) 单批 ≤100；scene/event 为冻结枚举字符串；position 1-based 可空；
--   3) client_ts 为客户端时间（±5 分钟容忍，超出仍记录，不拒绝）；
--   4) 只增不删；写入失败仅业务日志（P0 允许丢少量埋点，不引入 MQ）。
-- =============================================================================

CREATE TABLE recommend_events (
    id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_id   VARCHAR(64)     NOT NULL COMMENT '客户端生成事件 ID（唯一，幂等键，≤64）',
    user_id    BIGINT UNSIGNED NOT NULL,
    course_id  BIGINT UNSIGNED NOT NULL,
    scene      VARCHAR(16)     NOT NULL COMMENT 'HOME/COURSE_DETAIL/LEARNING',
    `event`    VARCHAR(16)     NOT NULL COMMENT 'EXPOSURE/CLICK/DETAIL_VIEW',
    position   INT             NULL COMMENT '1-based 曝光位置（可空）',
    client_ts  DATETIME(3)     NULL COMMENT '客户端时间（±5min 容忍，超出仍记录）',
    created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '服务端时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_recommend_events_event_id (event_id),
    KEY idx_recommend_events_user_created (user_id, created_at),
    KEY idx_recommend_events_scene_course_created (scene, course_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='推荐埋点事件（只增，eventId 幂等）';
