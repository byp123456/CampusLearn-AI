package com.campuslearn.order.dto;

import jakarta.validation.constraints.Size;

/**
 * 取消订单入参（Implements.md §5.4）。
 */
public record CancelOrderRequest(@Size(max = 200) String reason) {
}
