-- V4：审计与幂等（M1）
CREATE TABLE audit_logs (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    actor_id    BIGINT UNSIGNED NOT NULL,
    actor_role  VARCHAR(16)     NOT NULL,
    action      VARCHAR(64)     NOT NULL,
    target_type VARCHAR(32)     NOT NULL,
    target_id   VARCHAR(64)     NOT NULL,
    before_hash CHAR(64)        NULL,
    after_hash  CHAR(64)        NULL,
    result      VARCHAR(16)     NOT NULL,
    ip          VARCHAR(64)     NULL COMMENT '脱敏网段',
    user_agent  VARCHAR(256)    NULL,
    trace_id    VARCHAR(64)     NOT NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_audit_actor_time (actor_id, created_at),
    KEY idx_audit_action_time (action, created_at),
    KEY idx_audit_target (target_type, target_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='审计日志（只增不改）';

CREATE TABLE idempotency_records (
    idempotency_key VARCHAR(64)  NOT NULL,
    user_id         BIGINT UNSIGNED NULL,
    request_hash    CHAR(64)     NOT NULL,
    response_body   JSON         NULL,
    http_status     SMALLINT     NULL,
    state           VARCHAR(16)  NOT NULL COMMENT 'PROCESSING/COMPLETED',
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at      DATETIME(3)  NOT NULL,
    PRIMARY KEY (idempotency_key),
    KEY idx_idempotency_expires (expires_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='幂等记录（Key 24h）';
