package com.campuslearn.order.vo;

import java.time.OffsetDateTime;

/**
 * 订单列表项 VO（Implements.md §5.2）。
 */
public record OrderSummaryVO(
        long orderId,
        String orderNo,
        long userId,
        long courseId,
        String courseTitle,
        int amountCent,
        String status,
        OffsetDateTime createdAt) {
}

