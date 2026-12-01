package com.campuslearn.order.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 创建订单入参（Implements.md §5.1）：couponId 本期不做优惠，仅保留占位。
 */
public record CreateOrderRequest(
        @NotNull Long courseId,
        String couponId,
        @Size(max = 200) String remark) {
}
