package com.campuslearn.order.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.order.vo.OrderDetailVO;
import org.springframework.stereotype.Service;

/**
 * 取消订单服务（ORDER-03）：本人或 ADMIN；状态机校验由事务层保证。
 */
@Service
public class OrderCancelService {

    private final OrderTxService orderTxService;
    private final OrderQueryService orderQueryService;

    public OrderCancelService(OrderTxService orderTxService, OrderQueryService orderQueryService) {
        this.orderTxService = orderTxService;
        this.orderQueryService = orderQueryService;
    }

    public OrderDetailVO cancel(long orderId, String reason) {
        var user = CurrentUser.get();
        // 所有登录角色本人均可取消自己的订单（教师/运营也可作为学习者购买，D-L-17）
        boolean admin = user.role() == Role.ADMIN;
        orderTxService.cancel(orderId, user.userId(), admin, reason);
        return orderQueryService.detail(orderId);
    }
}

