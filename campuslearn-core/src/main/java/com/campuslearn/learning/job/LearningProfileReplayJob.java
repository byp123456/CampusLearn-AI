package com.campuslearn.learning.job;

import com.campuslearn.learning.service.LearningProfileAggregator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 画像 outbox 补偿任务：定时重放未聚合信号（异步聚合失败兜底，D-L-04）。
 */
@Slf4j
@Component
public class LearningProfileReplayJob {

    private final LearningProfileAggregator learningProfileAggregator;

    public LearningProfileReplayJob(LearningProfileAggregator learningProfileAggregator) {
        this.learningProfileAggregator = learningProfileAggregator;
    }

    @Scheduled(fixedDelayString = "${app.learning.profile-replay-ms:60000}",
            initialDelayString = "${app.learning.profile-replay-initial-ms:30000}")
    public void replay() {
        int processed = learningProfileAggregator.processPending(200);
        if (processed > 0) {
            log.info("学习画像 outbox 补偿聚合 {} 条", processed);
        }
    }
}
