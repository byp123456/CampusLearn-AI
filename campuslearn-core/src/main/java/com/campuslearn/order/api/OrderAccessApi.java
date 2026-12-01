package com.campuslearn.order.api;

import java.util.Optional;

/**
 * 订单模块对外只读接口（学习模块开通校验用）。
 *
 * <p>只读订单支付状态，不修改订单唯一索引/幂等逻辑（RED-04 不适用）。
 */
public interface OrderAccessApi {

    /**
     * 用户对课程的已支付订单 ID；无则 empty。
     */
    Optional<Long> paidOrderId(long userId, long courseId);
}
