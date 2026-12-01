package com.campuslearn.order.vo;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 订单详情 VO（Implements.md §5.3）：金额一律「分」；含支付信息与状态时间线。
 */
public record OrderDetailVO(
        long orderId,
        String orderNo,
        long userId,
        long courseId,
        Map<String, Object> courseSnapshot,
        int amountCent,
        String status,
        OffsetDateTime expireAt,
        OffsetDateTime paidAt,
        OffsetDateTime cancelledAt,
        String cancelReason,
        String remark,
        OffsetDateTime createdAt,
        PaymentVO payment,
        List<OrderTimelineVO> timeline) {
}

