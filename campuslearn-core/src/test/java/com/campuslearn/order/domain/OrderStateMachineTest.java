package com.campuslearn.order.domain;

import com.campuslearn.common.enums.OrderStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单状态机必须逐边覆盖 Implements.md §17.1。
 */
class OrderStateMachineTest {

    @Test
    void pendingPaymentCanBePaidCancelledOrExpired() {
        assertThat(OrderStateMachine.canTransit(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID)).isTrue();
        assertThat(OrderStateMachine.canTransit(OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELLED)).isTrue();
        assertThat(OrderStateMachine.canTransit(OrderStatus.PENDING_PAYMENT, OrderStatus.EXPIRED)).isTrue();
    }

    @Test
    void paidCanOnlyGoToRefunding() {
        assertThat(OrderStateMachine.canTransit(OrderStatus.PAID, OrderStatus.REFUNDING)).isTrue();
        assertThat(OrderStateMachine.canTransit(OrderStatus.PAID, OrderStatus.CANCELLED)).isFalse();
        assertThat(OrderStateMachine.canTransit(OrderStatus.PAID, OrderStatus.EXPIRED)).isFalse();
        assertThat(OrderStateMachine.canTransit(OrderStatus.PAID, OrderStatus.PENDING_PAYMENT)).isFalse();
    }

    @Test
    void refundingCanOnlyGoToRefunded() {
        assertThat(OrderStateMachine.canTransit(OrderStatus.REFUNDING, OrderStatus.REFUNDED)).isTrue();
        assertThat(OrderStateMachine.canTransit(OrderStatus.REFUNDING, OrderStatus.PAID)).isFalse();
    }

    @Test
    void terminalStatesCannotTransit() {
        for (OrderStatus terminal : new OrderStatus[]{
                OrderStatus.CANCELLED, OrderStatus.EXPIRED, OrderStatus.REFUNDED}) {
            for (OrderStatus target : OrderStatus.values()) {
                assertThat(OrderStateMachine.canTransit(terminal, target))
                        .as("%s -> %s should be rejected", terminal, target)
                        .isFalse();
            }
        }
    }

    @Test
    void assertTransitShouldThrow4002OnIllegalTransition() {
        assertThatThrownBy(() -> OrderStateMachine.assertTransit(OrderStatus.CANCELLED, OrderStatus.PAID))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ORDER_STATE_ILLEGAL));
    }

    @Test
    void nullArgumentsShouldBeRejected() {
        assertThat(OrderStateMachine.canTransit(null, OrderStatus.PAID)).isFalse();
        assertThat(OrderStateMachine.canTransit(OrderStatus.PAID, null)).isFalse();
    }
}
