package com.campuslearn.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.OrderStatus;
import com.campuslearn.order.api.OrderAccessApi;
import com.campuslearn.order.entity.Order;
import com.campuslearn.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 订单模块对外只读实现（学习模块开通校验）。
 */
@Service
public class OrderAccessServiceImpl implements OrderAccessApi {

    private final OrderMapper orderMapper;

    public OrderAccessServiceImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Override
    public Optional<Long> paidOrderId(long userId, long courseId) {
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, userId)
                .eq(Order::getCourseId, courseId)
                .eq(Order::getStatus, OrderStatus.PAID)
                .orderByDesc(Order::getId)
                .last("LIMIT 1"));
        return order == null ? Optional.empty() : Optional.of(order.getId());
    }
}
