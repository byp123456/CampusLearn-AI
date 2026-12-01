package com.campuslearn.order.domain;

import com.campuslearn.common.enums.OrderStatus;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 订单状态机（纯函数，无状态）。非法流转抛 {@link BizException}(4002)。
 *
 * <p>规则来源：Implements.md §17.1，M1 唯一事实源；修改需同步契约与测试。
 */
public final class OrderStateMachine {

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = new EnumMap<>(OrderStatus.class);

    static {
        ALLOWED.put(OrderStatus.PENDING_PAYMENT,
                EnumSet.of(OrderStatus.PAID, OrderStatus.CANCELLED, OrderStatus.EXPIRED));
        ALLOWED.put(OrderStatus.PAID, EnumSet.of(OrderStatus.REFUNDING));
        ALLOWED.put(OrderStatus.REFUNDING, EnumSet.of(OrderStatus.REFUNDED));
        ALLOWED.put(OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(OrderStatus.EXPIRED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED.put(OrderStatus.REFUNDED, EnumSet.noneOf(OrderStatus.class));
    }

    private OrderStateMachine() {
    }

    public static boolean canTransit(OrderStatus from, OrderStatus to) {
        return from != null && to != null && ALLOWED.getOrDefault(from, Collections.emptySet()).contains(to);
    }

    public static void assertTransit(OrderStatus from, OrderStatus to) {
        if (!canTransit(from, to)) {
            throw new BizException(ErrorCode.ORDER_STATE_ILLEGAL,
                    "订单状态不允许从 " + from + " 变更为 " + to);
        }
    }
}
