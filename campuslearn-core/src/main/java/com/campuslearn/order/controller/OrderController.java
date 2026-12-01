package com.campuslearn.order.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.order.dto.CancelOrderRequest;
import com.campuslearn.order.dto.CreateOrderRequest;
import com.campuslearn.order.service.OrderCancelService;
import com.campuslearn.order.service.OrderCreateService;
import com.campuslearn.order.service.OrderQueryService;
import com.campuslearn.order.service.PaymentCallbackService;
import com.campuslearn.order.vo.OrderDetailVO;
import com.campuslearn.order.vo.OrderSummaryVO;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 订单接口（Implements.md §5）：下单幂等、我的订单、详情、取消、支付回调。
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderCreateService orderCreateService;
    private final OrderQueryService orderQueryService;
    private final OrderCancelService orderCancelService;
    private final PaymentCallbackService paymentCallbackService;

    public OrderController(OrderCreateService orderCreateService, OrderQueryService orderQueryService,
                           OrderCancelService orderCancelService, PaymentCallbackService paymentCallbackService) {
        this.orderCreateService = orderCreateService;
        this.orderQueryService = orderQueryService;
        this.orderCancelService = orderCancelService;
        this.paymentCallbackService = paymentCallbackService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<OrderDetailVO>> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少 Idempotency-Key 请求头");
        }
        var result = orderCreateService.create(idempotencyKey, request);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.CREATED);
        if (result.replayed()) {
            builder.header("Idempotent-Replay", "true");
        }
        return builder.body(ApiResponse.ok(result.order()));
    }

    @GetMapping
    public ApiResponse<PageResult<OrderSummaryVO>> myOrders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(orderQueryService.myOrders(status, page, pageSize));
    }

    @GetMapping("/{orderId}")
    public ApiResponse<OrderDetailVO> detail(@PathVariable long orderId) {
        return ApiResponse.ok(orderQueryService.detail(orderId));
    }

    @PostMapping("/{orderId}/cancel")
    public ApiResponse<OrderDetailVO> cancel(@PathVariable long orderId,
                                             @Valid @RequestBody CancelOrderRequest request) {
        return ApiResponse.ok(orderCancelService.cancel(orderId, request.reason()));
    }

    /**
     * 支付回调（支付方 → 系统）：X-Sign HMAC 验签；重复回调按 paymentNo 幂等。
     */
    @PostMapping("/payment/callback")
    public ApiResponse<Map<String, Boolean>> callback(@RequestBody String rawBody,
                                                      @RequestHeader(value = "X-Sign", required = false) String sign) {
        paymentCallbackService.handle(rawBody, sign);
        return ApiResponse.ok(Map.of("ack", true));
    }
}
