package com.campuslearn.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campuslearn.common.audit.service.AuditCommand;
import com.campuslearn.common.audit.service.AuditService;
import com.campuslearn.common.enums.OrderStatus;
import com.campuslearn.common.enums.PaymentStatus;
import com.campuslearn.common.enums.RefundStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.course.api.CoursePurchaseInfo;
import com.campuslearn.order.api.OrderPaidEvent;
import com.campuslearn.order.domain.OrderNoGenerator;
import com.campuslearn.order.domain.OrderStateMachine;
import com.campuslearn.order.dto.CreateOrderRequest;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.entity.OrderStatusHistory;
import com.campuslearn.order.entity.Payment;
import com.campuslearn.order.entity.Refund;
import com.campuslearn.order.mapper.OrderMapper;
import com.campuslearn.order.mapper.OrderStatusHistoryMapper;
import com.campuslearn.order.mapper.PaymentMapper;
import com.campuslearn.order.mapper.RefundMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单事务层：订单创建、支付入账、取消、退款、过期关单的原子操作。
 *
 * <p>并发安全：依赖 RED-04 唯一索引 + 状态机 + 条件更新/行锁；事务内不调用远程服务。
 */
@Service
public class OrderTxService {

    private static final int EXPIRE_MINUTES_DEFAULT = 30;
    private static final int DIRECT_PAY_AMOUNT = 0;

    private final OrderMapper orderMapper;
    private final OrderStatusHistoryMapper historyMapper;
    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;
    private final OrderNoGenerator orderNoGenerator;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final int expireMinutes;

    public OrderTxService(OrderMapper orderMapper, OrderStatusHistoryMapper historyMapper,
                          PaymentMapper paymentMapper, RefundMapper refundMapper,
                          OrderNoGenerator orderNoGenerator, AuditService auditService,
                          ApplicationEventPublisher eventPublisher,
                          @Value("${app.order.expire-minutes:30}") int expireMinutes) {
        this.orderMapper = orderMapper;
        this.historyMapper = historyMapper;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.orderNoGenerator = orderNoGenerator;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
        this.expireMinutes = expireMinutes > 0 ? expireMinutes : EXPIRE_MINUTES_DEFAULT;
    }

    @Transactional
    public Order createOrder(long userId, CoursePurchaseInfo course, CreateOrderRequest request) {
        assertPurchasable(userId, course.courseId());
        Order order = new Order();
        order.setOrderNo(orderNoGenerator.next());
        order.setUserId(userId);
        order.setCourseId(course.courseId());
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("title", course.title());
        snapshot.put("priceCent", course.priceCent());
        order.setCourseSnapshot(snapshot);
        order.setAmountCent(course.priceCent());
        order.setRemark(request.remark());
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setExpireAt(LocalDateTime.now().plusMinutes(expireMinutes));
        order.setVersion(0);
        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException e) {
            // RED-04 唯一索引兜底：并发重复下单
            assertPurchasable(userId, course.courseId());
            throw new BizException(ErrorCode.DUPLICATE_REQUEST, "存在未完成订单，请勿重复下单");
        }
        appendHistory(order.getId(), null, OrderStatus.PENDING_PAYMENT, userId, "创建订单");
        return order;
    }

    /**
     * 支付回调入账：paymentNo 幂等；金额不一致 5001；仅 PENDING_PAYMENT → PAID。
     */
    @Transactional
    public Order markPaid(String orderNo, String paymentNo, int amountCent, LocalDateTime paidAt) {
        Payment existingPayment = paymentMapper.selectOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getPaymentNo, paymentNo).last("LIMIT 1"));
        if (existingPayment != null) {
            if (!existingPayment.getOrderNo().equals(orderNo)) {
                throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "回调 paymentNo 与订单不匹配");
            }
            Order existingOrder = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                    .eq(Order::getOrderNo, orderNo).last("LIMIT 1"));
            if (existingOrder != null && existingOrder.getStatus() == OrderStatus.PAID) {
                publishPaid(existingOrder); // 幂等回调：补偿可能未自动开通的学习档案
            }
            return existingOrder; // 重复回调幂等
        }
        Order order = orderMapper.selectByOrderNoForUpdate(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在");
        }
        if (order.getAmountCent() == null || order.getAmountCent() != amountCent) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "支付金额与订单金额不一致");
        }
        if (order.getStatus() == OrderStatus.PAID) {
            publishPaid(order);
            return order;
        }
        OrderStatus before = order.getStatus();
        OrderStateMachine.assertTransit(before, OrderStatus.PAID);
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(paidAt == null ? LocalDateTime.now() : paidAt);
        updateOrThrow(order);
        Payment payment = new Payment();
        payment.setPaymentNo(paymentNo);
        payment.setOrderId(order.getId());
        payment.setOrderNo(order.getOrderNo());
        payment.setAmountCent(amountCent);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setPaidAt(order.getPaidAt());
        try {
            paymentMapper.insert(payment);
        } catch (DuplicateKeyException e) {
            // 并发重复回调：保持幂等
            return order;
        }
        appendHistory(order.getId(), before, OrderStatus.PAID, null, "支付成功");
        publishPaid(order);
        return order;
    }

    @Transactional
    public Order cancel(long orderId, long actorId, boolean admin, String reason) {
        Order order = orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在");
        }
        if (!admin && !order.getUserId().equals(actorId)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        OrderStatus before = order.getStatus();
        OrderStateMachine.assertTransit(before, OrderStatus.CANCELLED);
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledAt(LocalDateTime.now());
        order.setCancelReason(reason);
        updateOrThrow(order);
        appendHistory(order.getId(), before, OrderStatus.CANCELLED, actorId, reason);
        return order;
    }

    /**
     * 退款（原型模拟：PAID → REFUNDING → REFUNDED 同事务完成）。
     */
    @Transactional
    public Refund refund(long orderId, int amountCent, String reason, long operatorId) {
        Order order = orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在");
        }
        if (amountCent > order.getAmountCent()) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "退款金额不能超过订单金额");
        }
        OrderStatus before = order.getStatus();
        OrderStateMachine.assertTransit(before, OrderStatus.REFUNDING);
        order.setStatus(OrderStatus.REFUNDING);
        updateOrThrow(order);
        appendHistory(order.getId(), before, OrderStatus.REFUNDING, operatorId, reason);

        OrderStateMachine.assertTransit(OrderStatus.REFUNDING, OrderStatus.REFUNDED);
        order.setStatus(OrderStatus.REFUNDED);
        updateOrThrow(order);
        appendHistory(order.getId(), OrderStatus.REFUNDING, OrderStatus.REFUNDED, operatorId, reason);

        Refund refund = new Refund();
        refund.setRefundNo("REF" + order.getOrderNo().substring(3));
        refund.setOrderId(order.getId());
        refund.setAmountCent(amountCent);
        refund.setStatus(RefundStatus.REFUNDED);
        refund.setReason(reason);
        refund.setOperatorId(operatorId);
        refund.setConfirmedAt(LocalDateTime.now());
        refundMapper.insert(refund);
        auditService.record(new AuditCommand(operatorId, "ADMIN", "ORDER_REFUND", "ORDER",
                String.valueOf(orderId), "PAID", "REFUNDED", true));
        return refund;
    }

    /**
     * 过期关单：条件更新避免并发覆盖，返回实际关闭数量。
     */
    @Transactional
    public int expireOrders(int limit) {
        List<Order> expired = orderMapper.selectExpiredPending(limit);
        int count = 0;
        for (Order order : expired) {
            int updated = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, OrderStatus.PENDING_PAYMENT)
                    .set(Order::getStatus, OrderStatus.EXPIRED)
                    .set(Order::getUpdatedAt, LocalDateTime.now()));
            if (updated > 0) {
                appendHistory(order.getId(), OrderStatus.PENDING_PAYMENT, OrderStatus.EXPIRED, null, "超时未支付");
                count++;
            }
        }
        return count;
    }

    /**
     * 发布支付成功事件（事务内发布，监听方 AFTER_COMMIT 消费，不阻塞支付主链路）。
     */
    private void publishPaid(Order order) {
        eventPublisher.publishEvent(new OrderPaidEvent(order.getId(), order.getUserId(), order.getCourseId()));
    }

    private void assertPurchasable(long userId, long courseId) {
        Long paid = orderMapper.selectCount(new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, userId)
                .eq(Order::getCourseId, courseId)
                .eq(Order::getStatus, OrderStatus.PAID));
        if (paid != null && paid > 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "已购买该课程");
        }
        Long pending = orderMapper.selectCount(new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, userId)
                .eq(Order::getCourseId, courseId)
                .eq(Order::getStatus, OrderStatus.PENDING_PAYMENT));
        if (pending != null && pending > 0) {
            throw new BizException(ErrorCode.DUPLICATE_REQUEST, "存在未支付订单，请勿重复下单");
        }
    }

    private void updateOrThrow(Order order) {
        int updated = orderMapper.updateById(order);
        if (updated == 0) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "订单状态已变化，请刷新后重试");
        }
    }

    private void appendHistory(Long orderId, OrderStatus from, OrderStatus to, Long operatorId, String reason) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(orderId);
        history.setFromStatus(from);
        history.setToStatus(to);
        history.setOperatorId(operatorId);
        history.setReason(reason);
        historyMapper.insert(history);
    }
}



