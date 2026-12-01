package com.campuslearn.order.job;

import com.campuslearn.order.service.OrderTxService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 过期关单定时任务（ORDER-01/§17.1）：每分钟扫描一次，批量条件更新，单实例假设。
 */
@Slf4j
@Component
public class OrderExpireJob {

    private static final int BATCH_LIMIT = 200;

    private final OrderTxService orderTxService;

    public OrderExpireJob(OrderTxService orderTxService) {
        this.orderTxService = orderTxService;
    }

    @Scheduled(fixedDelayString = "${app.order.expire-scan-ms:60000}",
            initialDelayString = "${app.order.expire-scan-initial-ms:30000}")
    public void scan() {
        int closed = orderTxService.expireOrders(BATCH_LIMIT);
        if (closed > 0) {
            log.info("过期关单 {} 笔", closed);
        }
    }
}
