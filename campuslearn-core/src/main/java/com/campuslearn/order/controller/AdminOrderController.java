package com.campuslearn.order.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.order.dto.RefundRequest;
import com.campuslearn.order.service.OrderQueryService;
import com.campuslearn.order.service.RefundService;
import com.campuslearn.order.vo.OrderDetailVO;
import com.campuslearn.order.vo.OrderSummaryVO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台订单接口（Implements.md §5.6/§10.2）：ADMIN。
 */
@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {

    private final OrderQueryService orderQueryService;
    private final RefundService refundService;

    public AdminOrderController(OrderQueryService orderQueryService, RefundService refundService) {
        this.orderQueryService = orderQueryService;
        this.refundService = refundService;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ApiResponse<PageResult<OrderSummaryVO>> list(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(orderQueryService.adminList(userId, courseId, status,
                parseTime(from), parseTime(to), page, pageSize));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{orderId}/refund")
    public ApiResponse<OrderDetailVO> refund(@PathVariable long orderId,
                                             @Valid @RequestBody RefundRequest request) {
        return ApiResponse.ok(refundService.refund(orderId, request));
    }

    private java.time.OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return java.time.OffsetDateTime.parse(value);
        } catch (Exception e) {
            throw new com.campuslearn.common.exception.BizException(
                    com.campuslearn.common.error.ErrorCode.PARAM_INVALID, "时间格式非法：" + value);
        }
    }
}


