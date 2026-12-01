package com.campuslearn.common.idempotency.job;

import com.campuslearn.common.idempotency.service.IdempotencyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 幂等记录清理：每日清理超过 24h 的记录（O-03 / D-M1-05）。
 */
@Slf4j
@Component
public class IdempotencyPurgeJob {

    private final IdempotencyService idempotencyService;

    public IdempotencyPurgeJob(IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    @Scheduled(cron = "${app.idempotency.purge-cron:0 30 3 * * *}")
    public void purge() {
        int deleted = idempotencyService.purgeExpired(LocalDateTime.now());
        if (deleted > 0) {
            log.info("清理过期幂等记录 {} 条", deleted);
        }
    }
}
