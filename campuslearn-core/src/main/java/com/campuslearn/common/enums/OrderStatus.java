package com.campuslearn.common.enums;

/**
 * 订单状态机（Implements.md §17.1）：
 * PENDING_PAYMENT → PAID | CANCELLED | EXPIRED；PAID → REFUNDING → REFUNDED。
 */
public enum OrderStatus {
    PENDING_PAYMENT,
    PAID,
    CANCELLED,
    EXPIRED,
    REFUNDING,
    REFUNDED
}
