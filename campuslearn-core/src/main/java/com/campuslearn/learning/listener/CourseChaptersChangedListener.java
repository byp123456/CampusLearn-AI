package com.campuslearn.learning.listener;

import com.campuslearn.course.api.CourseChaptersChangedEvent;
import com.campuslearn.learning.service.LearningStatsRecalcService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 课程章节集合变化 → 学习档案统计重算（MAJ-06 / D-L-19）。
 *
 * <p>课程写事务提交后消费；异常只记录不回传（课程写入已提交成功，不因学习侧统计失败而失败）。
 * 监听器在 AFTER_COMMIT 阶段，因此重算服务必须走独立新事务（{@code REQUIRES_NEW}）。
 */
@Slf4j
@Component
public class CourseChaptersChangedListener {

    private final LearningStatsRecalcService learningStatsRecalcService;

    public CourseChaptersChangedListener(LearningStatsRecalcService learningStatsRecalcService) {
        this.learningStatsRecalcService = learningStatsRecalcService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChaptersChanged(CourseChaptersChangedEvent event) {
        try {
            learningStatsRecalcService.recalculateCourseEnrollments(event.courseId());
        } catch (RuntimeException e) {
            log.error("章节变化后重算学习档案统计失败 courseId={}", event.courseId(), e);
        }
    }
}
