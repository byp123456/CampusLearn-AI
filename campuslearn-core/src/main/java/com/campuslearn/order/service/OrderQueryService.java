package com.campuslearn.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.OrderStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.order.converter.OrderConverter;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.entity.OrderStatusHistory;
import com.campuslearn.order.entity.Payment;
import com.campuslearn.order.mapper.OrderMapper;
import com.campuslearn.order.mapper.OrderStatusHistoryMapper;
import com.campuslearn.order.mapper.PaymentMapper;
import com.campuslearn.order.vo.OrderDetailVO;
import com.campuslearn.order.vo.OrderSummaryVO;
import com.campuslearn.order.vo.OrderTimelineVO;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 订单查询：我的订单/后台订单列表、订单详情（本人或管理员），含支付信息与状态时间线。
 */
@Service
public class OrderQueryService {

    private final OrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final OrderStatusHistoryMapper historyMapper;
    private final OrderConverter orderConverter;

    public OrderQueryService(OrderMapper orderMapper, PaymentMapper paymentMapper,
                             OrderStatusHistoryMapper historyMapper, OrderConverter orderConverter) {
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.historyMapper = historyMapper;
        this.orderConverter = orderConverter;
    }

    public OrderDetailVO detail(long orderId) {
        Order order = requireOrder(orderId);
        assertVisible(order);
        Payment payment = paymentMapper.selectOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId).last("LIMIT 1"));
        List<OrderTimelineVO> timeline = historyMapper.selectList(new LambdaQueryWrapper<OrderStatusHistory>()
                        .eq(OrderStatusHistory::getOrderId, orderId)
                        .orderByAsc(OrderStatusHistory::getId))
                .stream().map(orderConverter::toTimelineVO).toList();
        return orderConverter.toDetail(order, payment, timeline);
    }

    public PageResult<OrderSummaryVO> myOrders(String status, int page, int pageSize) {
        return query(CurrentUser.id(), null, null, status, null, null, page, pageSize);
    }

    /**
     * 后台订单查询（ADMIN）：可按用户/课程/状态筛选。
     */
    public PageResult<OrderSummaryVO> adminList(Long userId, Long courseId, String status,
                                                java.time.OffsetDateTime from, java.time.OffsetDateTime to,
                                                int page, int pageSize) {
        if (CurrentUser.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return query(userId, userId, courseId, status, from, to, page, pageSize);
    }

    private PageResult<OrderSummaryVO> query(Long fixedUserId, Long filterUserId, Long courseId,
                                             String status, java.time.OffsetDateTime from,
                                             java.time.OffsetDateTime to, int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        if (fixedUserId != null) {
            wrapper.eq(Order::getUserId, fixedUserId);
        }
        if (filterUserId != null) {
            wrapper.eq(Order::getUserId, filterUserId);
        }
        if (courseId != null) {
            wrapper.eq(Order::getCourseId, courseId);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(Order::getStatus, parseStatus(status));
        }
        if (from != null) {
            wrapper.ge(Order::getCreatedAt, from.toLocalDateTime());
        }
        if (to != null) {
            wrapper.le(Order::getCreatedAt, to.toLocalDateTime());
        }
        wrapper.orderByDesc(Order::getId);
        Page<Order> result = orderMapper.selectPage(new Page<>(page, pageSize), wrapper);
        List<OrderSummaryVO> records = result.getRecords().stream().map(orderConverter::toSummary).toList();
        return new PageResult<>(records, result.getCurrent(), result.getSize(), result.getTotal(), result.getPages());
    }

    private void assertVisible(Order order) {
        var current = CurrentUser.get();
        boolean admin = current.role() == Role.ADMIN;
        if (!admin && !Objects.equals(order.getUserId(), current.userId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    private Order requireOrder(long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在");
        }
        return order;
    }

    static OrderStatus parseStatus(String status) {
        try {
            return OrderStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的订单状态：" + status);
        }
    }
}


