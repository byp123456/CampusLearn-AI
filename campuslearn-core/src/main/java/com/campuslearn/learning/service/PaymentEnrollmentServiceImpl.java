package com.campuslearn.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.EntitlementSource;
import com.campuslearn.common.enums.LearningSignalType;
import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.course.api.CourseStatsApi;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * 支付成功自动开通学习实现（BLK-01 / D-L-20）。
 *
 * <p>事务语义：{@code REQUIRES_NEW} 保证「档案 insert + student_count +1 + outbox 信号」
 * 是一个真正可提交/可回滚的原子单元；监听器只负责调用与兜底日志（失败不阻塞支付）。
 * 画像聚合通过 {@link AfterCommitRunner} 注册在**新事务**的 afterCommit 上，
 * 不会丢失（若进程异常，仍有 {@code LearningProfileReplayJob} 按 outbox 重放兜底）。
 *
 * <p>模块边界：只经 {@code course/api}（{@link CourseQueryApi}/{@link CourseStatsApi}）与
 * learning 自身 Mapper 交互，不跨模块 JOIN。
 */
@Slf4j
@Service
public class PaymentEnrollmentServiceImpl implements PaymentEnrollmentService {

    private final LearningEnrollmentMapper enrollmentMapper;
    private final CourseQueryApi courseQueryApi;
    private final CourseStatsApi courseStatsApi;
    private final LearningSignalPublisher signalPublisher;
    private final LearningProfileAggregator profileAggregator;

    public PaymentEnrollmentServiceImpl(LearningEnrollmentMapper enrollmentMapper,
                                        CourseQueryApi courseQueryApi,
                                        CourseStatsApi courseStatsApi,
                                        LearningSignalPublisher signalPublisher,
                                        LearningProfileAggregator profileAggregator) {
        this.enrollmentMapper = enrollmentMapper;
        this.courseQueryApi = courseQueryApi;
        this.courseStatsApi = courseStatsApi;
        this.signalPublisher = signalPublisher;
        this.profileAggregator = profileAggregator;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean grantPurchase(long userId, long courseId, long orderId) {
        if (findEnrollment(userId, courseId) != null) {
            log.debug("学习档案已存在，跳过自动开通 userId={} courseId={}", userId, courseId);
            return false;
        }
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        LearningEnrollment enrollment = new LearningEnrollment();
        enrollment.setUserId(userId);
        enrollment.setCourseId(courseId);
        enrollment.setEntitlementSource(EntitlementSource.PURCHASE);
        enrollment.setSourceOrderId(orderId);
        enrollment.setTotalChapters(course.chapters() == null ? 0 : course.chapters().size());
        enrollment.setCompletedChapters(0);
        enrollment.setProgressSum(0);
        enrollment.setProgressPercent(0);
        enrollment.setStatus(LearningStatus.NOT_STARTED);
        try {
            enrollmentMapper.insert(enrollment);
        } catch (DuplicateKeyException e) {
            // 幂等：并发/重复支付事件（唯一索引 uk(user_id, course_id) 兜底）
            log.debug("并发自动开通已存在学习档案 userId={} courseId={}", userId, courseId);
            return false;
        }
        courseStatsApi.incrementStudentCount(courseId);
        signalPublisher.publish(userId, courseId, null, LearningSignalType.ENROLL,
                Map.of("totalChapters", enrollment.getTotalChapters(), "source", "ORDER_PAID"));
        // 注册在 REQUIRES_NEW 新事务上的 afterCommit：新事务提交后异步聚合画像（BLK-01③）
        AfterCommitRunner.run(() -> profileAggregator.aggregateAsync(userId));
        return true;
    }

    private LearningEnrollment findEnrollment(long userId, long courseId) {
        return enrollmentMapper.selectOne(new LambdaQueryWrapper<LearningEnrollment>()
                .eq(LearningEnrollment::getUserId, userId)
                .eq(LearningEnrollment::getCourseId, courseId)
                .last("LIMIT 1"));
    }
}
