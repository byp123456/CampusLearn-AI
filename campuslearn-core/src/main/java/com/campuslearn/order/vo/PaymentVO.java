package com.campuslearn.order.vo;

import java.time.OffsetDateTime;

/**
 * 支付信息 VO（订单详情内嵌）。
 */
public record PaymentVO(String paymentNo, int amountCent, String status, OffsetDateTime paidAt) {
}
