package com.campuslearn.order.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.order.dto.RefundRequest;
import com.campuslearn.order.vo.OrderDetailVO;
import org.springframework.stereotype.Service;

/**
 * 退款服务（ORDER-03，ADMIN）：二次确认 + 状态机 + 审计。
 */
@Service
public class RefundService {

    private final OrderTxService orderTxService;
    private final OrderQueryService orderQueryService;
    public RefundService(OrderTxService orderTxService, OrderQueryService orderQueryService) {
        this.orderTxService = orderTxService;
        this.orderQueryService = orderQueryService;
    }

    public OrderDetailVO refund(long orderId, RefundRequest request) {
        if (!Boolean.TRUE.equals(request.confirm())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "退款需二次确认（confirm=true）");
        }
        var user = CurrentUser.get();
        if (user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        orderTxService.refund(orderId, request.amountCent(), request.reason(), user.userId());
        return orderQueryService.detail(orderId);
    }
}

