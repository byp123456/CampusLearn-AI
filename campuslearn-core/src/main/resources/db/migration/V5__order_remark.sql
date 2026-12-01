-- V5：订单备注（Implements.md §5.1 remark 可选，订单详情回显）
ALTER TABLE orders
    ADD COLUMN remark VARCHAR(200) NULL COMMENT '下单备注' AFTER amount_cent;
