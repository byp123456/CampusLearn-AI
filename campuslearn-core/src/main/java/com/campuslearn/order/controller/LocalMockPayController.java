package com.campuslearn.order.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.order.service.LocalMockPaymentService;
import com.campuslearn.order.vo.OrderDetailVO;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本地演示用模拟支付入口（D-FE-04）：仅 {@code local} profile 注册，生产不暴露。
 */
@RestController
@Profile("local")
@RequestMapping("/api/v1/orders")
public class LocalMockPayController {

    private final LocalMockPaymentService localMockPaymentService;

    public LocalMockPayController(LocalMockPaymentService localMockPaymentService) {
        this.localMockPaymentService = localMockPaymentService;
    }

    @PostMapping("/{orderId}/mock-pay")
    public ApiResponse<OrderDetailVO> mockPay(@PathVariable long orderId) {
        return ApiResponse.ok(localMockPaymentService.pay(orderId));
    }
}
