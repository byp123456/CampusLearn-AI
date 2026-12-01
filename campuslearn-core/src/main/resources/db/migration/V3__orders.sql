-- V3：订单域（M1）
-- ★ RED-04 已人工批准（2026-11-30）：orders.active_flag 生成列 + uk_orders_user_course_active
--   语义：同一用户同一课程仅允许 1 张 PENDING_PAYMENT/PAID 订单；取消/过期后 active_flag 为 NULL 自动释放名额。
CREATE TABLE orders (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    order_no        CHAR(20)        NOT NULL,
    user_id         BIGINT UNSIGNED NOT NULL,
    course_id       BIGINT UNSIGNED NOT NULL,
    course_snapshot JSON            NOT NULL COMMENT '下单时冻结：title/priceCent',
    amount_cent     INT UNSIGNED    NOT NULL COMMENT '单位：分',
    status          VARCHAR(20)     NOT NULL,
    expire_at       DATETIME(3)     NOT NULL,
    paid_at         DATETIME(3)     NULL,
    cancelled_at    DATETIME(3)     NULL,
    cancel_reason   VARCHAR(200)    NULL,
    version         INT             NOT NULL DEFAULT 0,
    active_flag     TINYINT GENERATED ALWAYS AS
                    (CASE WHEN status IN ('PENDING_PAYMENT', 'PAID') THEN 1 ELSE NULL END) STORED
                    COMMENT 'RED-04：只对未完成/已支付订单生效',
    created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_orders_order_no (order_no),
    UNIQUE KEY uk_orders_user_course_active (user_id, course_id, active_flag),
    KEY idx_orders_user_status (user_id, status, id),
    KEY idx_orders_status_expire (status, expire_at),
    KEY idx_orders_course (course_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='订单';

CREATE TABLE order_status_histories (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    order_id    BIGINT UNSIGNED NOT NULL,
    from_status VARCHAR(20)     NULL,
    to_status   VARCHAR(20)     NOT NULL,
    operator_id BIGINT UNSIGNED NULL,
    reason      VARCHAR(200)    NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_order_history_order (order_id, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='订单状态历史';

CREATE TABLE payments (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    payment_no  VARCHAR(40)     NOT NULL,
    order_id    BIGINT UNSIGNED NOT NULL,
    order_no    CHAR(20)        NOT NULL,
    amount_cent INT UNSIGNED    NOT NULL,
    status      VARCHAR(16)     NOT NULL,
    paid_at     DATETIME(3)     NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_payments_payment_no (payment_no),
    KEY idx_payments_order (order_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='支付流水';

CREATE TABLE refunds (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    refund_no    VARCHAR(40)     NOT NULL,
    order_id     BIGINT UNSIGNED NOT NULL,
    amount_cent  INT UNSIGNED    NOT NULL,
    status       VARCHAR(16)     NOT NULL,
    reason       VARCHAR(200)    NULL,
    operator_id  BIGINT UNSIGNED NOT NULL,
    created_at   DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    confirmed_at DATETIME(3)     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refunds_refund_no (refund_no),
    UNIQUE KEY uk_refunds_order (order_id),
    KEY idx_refunds_status (status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='退款单（原型一单一退款）';
