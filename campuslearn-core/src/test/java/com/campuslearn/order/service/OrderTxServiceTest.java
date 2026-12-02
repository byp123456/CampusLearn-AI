package com.campuslearn.order.service;

import com.campuslearn.common.audit.service.AuditService;
import com.campuslearn.common.enums.OrderStatus;
import com.campuslearn.common.enums.PaymentStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.course.api.CoursePurchaseInfo;
import com.campuslearn.order.domain.OrderNoGenerator;
import com.campuslearn.order.dto.CreateOrderRequest;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.entity.OrderStatusHistory;
import com.campuslearn.order.entity.Payment;
import com.campuslearn.order.mapper.OrderMapper;
import com.campuslearn.order.mapper.OrderStatusHistoryMapper;
import com.campuslearn.order.mapper.PaymentMapper;
import com.campuslearn.order.mapper.RefundMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单事务层关键路径单测（R-01）：金额校验、状态机、取消权限、过期关单条件更新、退款审计同事务。
 */
@ExtendWith(MockitoExtension.class)
class OrderTxServiceTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private OrderStatusHistoryMapper historyMapper;
    @Mock
    private PaymentMapper paymentMapper;
    @Mock
    private RefundMapper refundMapper;
    @Mock
    private OrderNoGenerator orderNoGenerator;
    @Mock
    private AuditService auditService;
    @Mock
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    private OrderTxService orderTxService;

    @BeforeEach
    void setUp() {
        orderTxService = new OrderTxService(orderMapper, historyMapper, paymentMapper, refundMapper,
                orderNoGenerator, auditService, eventPublisher, 30);
    }

    @Test
    void markPaidShouldInsertPaymentAndHistory() {
        Order order = order(OrderStatus.PENDING_PAYMENT, 9900);
        when(paymentMapper.selectOne(any())).thenReturn(null);
        when(orderMapper.selectByOrderNoForUpdate("ORD1")).thenReturn(order);
        when(orderMapper.updateById(any(Order.class))).thenReturn(1);
        when(paymentMapper.insert(any(Payment.class))).thenReturn(1);

        Order paid = orderTxService.markPaid("ORD1", "PAY1", 9900, LocalDateTime.now());

        assertThat(paid.getStatus()).isEqualTo(OrderStatus.PAID);
        ArgumentCaptor<Payment> paymentCaptor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentMapper).insert(paymentCaptor.capture());
        assertThat(paymentCaptor.getValue().getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        verify(historyMapper).insert(any(OrderStatusHistory.class));
        verify(eventPublisher).publishEvent(any(com.campuslearn.order.api.OrderPaidEvent.class));
    }

    @Test
    void markPaidShouldRejectAmountMismatch() {
        when(paymentMapper.selectOne(any())).thenReturn(null);
        when(orderMapper.selectByOrderNoForUpdate("ORD1")).thenReturn(order(OrderStatus.PENDING_PAYMENT, 9900));

        assertThatThrownBy(() -> orderTxService.markPaid("ORD1", "PAY1", 100, LocalDateTime.now()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
        verify(orderMapper, never()).updateById(any(Order.class));
    }

    @Test
    void markPaidShouldRejectIllegalTransition() {
        when(paymentMapper.selectOne(any())).thenReturn(null);
        when(orderMapper.selectByOrderNoForUpdate("ORD1")).thenReturn(order(OrderStatus.EXPIRED, 9900));

        assertThatThrownBy(() -> orderTxService.markPaid("ORD1", "PAY1", 9900, LocalDateTime.now()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ORDER_STATE_ILLEGAL));
    }

    @Test
    void duplicateCallbackShouldBeIdempotent() {
        Payment existing = new Payment();
        existing.setPaymentNo("PAY1");
        existing.setOrderNo("ORD1");
        when(paymentMapper.selectOne(any())).thenReturn(existing);
        when(orderMapper.selectOne(any())).thenReturn(order(OrderStatus.PAID, 9900));

        orderTxService.markPaid("ORD1", "PAY1", 9900, LocalDateTime.now());

        verify(orderMapper, never()).updateById(any(Order.class));
        verify(historyMapper, never()).insert(any(OrderStatusHistory.class));
    }

    @Test
    void cancelShouldRejectOtherUser() {
        when(orderMapper.selectByIdForUpdate(1L)).thenReturn(order(OrderStatus.PENDING_PAYMENT, 9900));

        assertThatThrownBy(() -> orderTxService.cancel(1L, 999L, false, "test"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(orderMapper, never()).updateById(any(Order.class));
    }

    @Test
    void expireOrdersShouldOnlyClosePendingOrders() {
        Order first = order(OrderStatus.PENDING_PAYMENT, 9900);
        first.setId(11L);
        Order second = order(OrderStatus.PENDING_PAYMENT, 9900);
        second.setId(12L);
        when(orderMapper.selectExpiredPending(200)).thenReturn(List.of(first, second));
        when(orderMapper.update(any(), any())).thenReturn(1, 0);

        int closed = orderTxService.expireOrders(200);

        assertThat(closed).isEqualTo(1);
        verify(historyMapper).insert(any(OrderStatusHistory.class));
    }

    @Test
    void refundShouldRejectUnpaidOrder() {
        when(orderMapper.selectByIdForUpdate(1L)).thenReturn(order(OrderStatus.CANCELLED, 9900));

        assertThatThrownBy(() -> orderTxService.refund(1L, 9900, "refund", 3L))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ORDER_STATE_ILLEGAL));
    }

    @Test
    void refundShouldWriteAuditInSameTransactionPath() {
        Order order = order(OrderStatus.PAID, 9900);
        order.setId(1L);
        when(orderMapper.selectByIdForUpdate(1L)).thenReturn(order);
        when(orderMapper.updateById(any(Order.class))).thenReturn(1);
        when(refundMapper.insert(any(com.campuslearn.order.entity.Refund.class))).thenReturn(1);

        orderTxService.refund(1L, 9900, "refund", 3L);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.REFUNDED);
        verify(auditService).record(any());
    }

    @Test
    void createOrderShouldInsertPendingOrderWithSnapshot() {
        when(orderNoGenerator.next()).thenReturn("ORD1");
        when(orderMapper.selectCount(any())).thenReturn(0L);
        when(orderMapper.insert(any(Order.class))).thenAnswer(invocation -> {
            invocation.<Order>getArgument(0).setId(1L);
            return 1;
        });

        Order order = orderTxService.createOrder(10001L,
                new CoursePurchaseInfo(7L, "课程", 9900, "ON_SHELF"),
                new CreateOrderRequest(7L, null, "备注"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(order.getAmountCent()).isEqualTo(9900);
        assertThat(order.getCourseSnapshot()).containsEntry("title", "课程");
        assertThat(order.getRemark()).isEqualTo("备注");
        verify(historyMapper).insert(any(OrderStatusHistory.class));
    }

    private Order order(OrderStatus status, int amountCent) {
        Order order = new Order();
        order.setId(1L);
        order.setOrderNo("ORD1");
        order.setUserId(10001L);
        order.setCourseId(7L);
        order.setAmountCent(amountCent);
        order.setStatus(status);
        order.setVersion(0);
        order.setExpireAt(LocalDateTime.now().plusMinutes(30));
        return order;
    }
}


