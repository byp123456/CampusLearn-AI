package com.campuslearn.order.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.mapper.OrderMapper;
import com.campuslearn.order.vo.OrderDetailVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Profile;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * local 环境模拟支付（D-FE-04）：生成与真实回调相同格式的请求体 + HMAC 签名，走真实回调链路。
 */
@Slf4j
@Service
@Profile("local")
public class LocalMockPaymentService {

    private final OrderMapper orderMapper;
    private final PaymentCallbackService paymentCallbackService;
    private final OrderQueryService orderQueryService;
    private final ObjectMapper objectMapper;

    @PostConstruct
    void logMockPayEnabled() {
        log.info("模拟支付已启用：POST /api/v1/orders/{orderId}/mock-pay（仅 local profile）");
    }

    public LocalMockPaymentService(OrderMapper orderMapper, PaymentCallbackService paymentCallbackService,
                                   OrderQueryService orderQueryService, ObjectMapper objectMapper) {
        this.orderMapper = orderMapper;
        this.paymentCallbackService = paymentCallbackService;
        this.orderQueryService = orderQueryService;
        this.objectMapper = objectMapper;
    }

    public OrderDetailVO pay(long orderId) {
        var user = CurrentUser.get();
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在");
        }
        if (user.role() != Role.ADMIN && !order.getUserId().equals(user.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", order.getOrderNo());
        payload.put("paymentNo", "MOCK" + System.currentTimeMillis());
        payload.put("amountCent", order.getAmountCent());
        payload.put("status", "SUCCESS");
        payload.put("paidAt", OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString());
        try {
            String rawBody = objectMapper.writeValueAsString(payload);
            paymentCallbackService.handle(rawBody, paymentCallbackService.sign(rawBody));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("模拟支付请求体构造失败", e);
        }
        return orderQueryService.detail(orderId);
    }
}

