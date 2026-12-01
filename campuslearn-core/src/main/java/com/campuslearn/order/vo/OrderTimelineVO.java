package com.campuslearn.order.vo;

import java.time.OffsetDateTime;

/**
 * 订单状态时间线 VO（订单详情内嵌，Implements.md §5.3）。
 */
public record OrderTimelineVO(
        String fromStatus,
        String toStatus,
        String reason,
        Long operatorId,
        OffsetDateTime createdAt) {
}
