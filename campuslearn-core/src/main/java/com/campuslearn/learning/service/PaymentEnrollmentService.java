package com.campuslearn.learning.service;

/**
 * 支付成功自动开通学习（BLK-01）：独立 Bean + {@code REQUIRES_NEW} 新事务。
 *
 * <p>为什么必须独立 Bean：{@link com.campuslearn.learning.listener.PaymentEnrollmentListener}
 * 在订单事务 {@code AFTER_COMMIT} 阶段执行；此时原事务已提交但事务资源尚未 cleanup
 * （Spring 6.1 语义），若继续走默认 {@code REQUIRED} 传播会「加入已完成的事务」，
 * 写入没有真正的提交点、失败也无法整体回滚。因此开通动作必须显式开启新事务。
 */
public interface PaymentEnrollmentService {

    /**
     * 在独立新事务中创建 PURCHASE 学习档案、累加课程学习人数、写 ENROLL 画像信号，
     * 并在新事务提交后触发画像异步聚合。重复/并发支付事件幂等（唯一索引兜底）。
     *
     * @return {@code true} 本次新开通；{@code false} 档案已存在（幂等跳过）
     */
    boolean grantPurchase(long userId, long courseId, long orderId);
}
