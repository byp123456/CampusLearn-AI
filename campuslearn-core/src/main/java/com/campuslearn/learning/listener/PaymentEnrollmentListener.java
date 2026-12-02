package com.campuslearn.learning.listener;

import com.campuslearn.learning.service.PaymentEnrollmentService;
import com.campuslearn.order.api.OrderPaidEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 支付成功自动开通学习（事务提交后消费，失败不影响支付/订单）。
 *
 * <p>BLK-01 修复：监听器处于 {@code AFTER_COMMIT} 阶段（原订单事务已提交但资源未 cleanup），
 * 只调用独立 Bean 的 `REQUIRES_NEW` 方法，让「档案 + 人数 + outbox」在真正的新事务中原子提交。
 * 失败时前端订单详情提供「去学习」兜底入口（会显式调用 enroll），并记录错误日志等待补偿。
 */
@Slf4j
@Component
public class PaymentEnrollmentListener {

    private final PaymentEnrollmentService paymentEnrollmentService;

    public PaymentEnrollmentListener(PaymentEnrollmentService paymentEnrollmentService) {
        this.paymentEnrollmentService = paymentEnrollmentService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderPaid(OrderPaidEvent event) {
        try {
            boolean created = paymentEnrollmentService.grantPurchase(
                    event.userId(), event.courseId(), event.orderId());
            log.info("支付成功自动开通学习 userId={} courseId={} orderId={} created={}",
                    event.userId(), event.courseId(), event.orderId(), created);
        } catch (RuntimeException e) {
            log.error("支付成功自动开通学习失败 userId={} courseId={} orderId={}",
                    event.userId(), event.courseId(), event.orderId(), e);
        }
    }
}
