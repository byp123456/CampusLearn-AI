package com.campuslearn.order.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.idempotency.service.IdempotencyGuard;
import com.campuslearn.common.idempotency.service.IdempotencyService;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.course.api.CoursePurchaseInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.order.dto.CreateOrderRequest;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.vo.OrderDetailVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

/**
 * 创建订单编排（ORDER-01/02）：幂等键（DB 权威 + Redis 快速预判）→ 课程校验 → 订单事务 → 缓存响应。
 *
 * <p>幂等语义（Implements.md §1.6）：同 Key 同体返回首次结果；异体 4003；并发 4003。
 */
@Service
public class OrderCreateService {

    private final OrderTxService orderTxService;
    private final CourseQueryApi courseQueryApi;
    private final OrderQueryService orderQueryService;
    private final IdempotencyService idempotencyService;
    private final IdempotencyGuard idempotencyGuard;
    private final ObjectMapper objectMapper;

    public OrderCreateService(OrderTxService orderTxService, CourseQueryApi courseQueryApi,
                              OrderQueryService orderQueryService, IdempotencyService idempotencyService,
                              IdempotencyGuard idempotencyGuard, ObjectMapper objectMapper) {
        this.orderTxService = orderTxService;
        this.courseQueryApi = courseQueryApi;
        this.orderQueryService = orderQueryService;
        this.idempotencyService = idempotencyService;
        this.idempotencyGuard = idempotencyGuard;
        this.objectMapper = objectMapper;
    }

    public record OrderCreateResult(OrderDetailVO order, boolean replayed) {
    }

    public OrderCreateResult create(String idempotencyKey, CreateOrderRequest request) {
        long userId = CurrentUser.id();
        String requestHash = IdempotencyService.requestHash(canonical(request));

        var replay = idempotencyService.findReplay(idempotencyKey, requestHash, userId);
        if (replay.isPresent()) {
            return new OrderCreateResult(readStored(replay.get().responseBody()), true);
        }
        if (!idempotencyGuard.tryAcquire(idempotencyKey)) {
            throw new BizException(ErrorCode.IDEMPOTENCY_CONFLICT, "相同请求正在处理中，请稍后重试");
        }
        boolean acquired = false;
        try {
            idempotencyService.acquire(idempotencyKey, userId, requestHash);
            acquired = true;
            CoursePurchaseInfo course = courseQueryApi.purchaseInfo(request.courseId());
            Order order = orderTxService.createOrder(userId, course, request);
            OrderDetailVO detail = orderQueryService.detail(order.getId());
            String responseBody;
            try {
                responseBody = objectMapper.writeValueAsString(detail);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("下单响应序列化失败", e);
            }
            idempotencyService.complete(idempotencyKey, responseBody, 201);
            return new OrderCreateResult(detail, false);
        } catch (RuntimeException e) {
            if (acquired) {
                idempotencyService.release(idempotencyKey);
            }
            throw e;
        } finally {
            idempotencyGuard.release(idempotencyKey);
        }
    }

    private String canonical(CreateOrderRequest request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("下单请求序列化失败", e);
        }
    }

    private OrderDetailVO readStored(String responseBody) {
        try {
            return objectMapper.readValue(responseBody, OrderDetailVO.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("幂等响应快照损坏", e);
        }
    }
}



