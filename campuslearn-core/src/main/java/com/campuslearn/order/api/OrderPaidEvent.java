package com.campuslearn.order.api;

/**
 * 订单支付成功领域事件（order → learning 单向事件，事务提交后消费）。
 *
 * <p>学习模块监听该事件自动开通学习档案（支付成功即可在“我的学习”看到），
 * 事件在订单事务内发布、`@TransactionalEventListener(AFTER_COMMIT)` 消费，不阻塞支付主链路。
 */
public record OrderPaidEvent(long orderId, long userId, long courseId) {
}
