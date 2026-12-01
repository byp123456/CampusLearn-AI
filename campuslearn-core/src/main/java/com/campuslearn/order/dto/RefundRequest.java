package com.campuslearn.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 退款入参（Implements.md §5.6）：必须二次确认。
 */
public record RefundRequest(
        @NotNull @Min(1) Integer amountCent,
        @Size(max = 200) String reason,
        @NotNull Boolean confirm) {
}
