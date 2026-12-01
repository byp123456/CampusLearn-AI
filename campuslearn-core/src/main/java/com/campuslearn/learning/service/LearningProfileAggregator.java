package com.campuslearn.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.LearningSignalType;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.entity.LearningSignal;
import com.campuslearn.learning.entity.UserLearningProfile;
import com.campuslearn.learning.mapper.LearningSignalMapper;
import com.campuslearn.learning.mapper.UserLearningProfileMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 画像聚合器：事务提交后异步消费 outbox 信号，聚合用户学习画像（D-L-04）。
 *
 * <p>幂等：每条信号先做 {@code consumed 0→1} 条件更新，只有成功置位的请求才应用聚合；
 * 失败回滚同时回滚标记，可安全重放（至少一次 → 恰好一次效果）。
 */
@Slf4j
@Service
public class LearningProfileAggregator {

    private static final int RECENT_COURSE_LIMIT = 20;

    private final LearningSignalMapper learningSignalMapper;
    private final UserLearningProfileMapper userLearningProfileMapper;
    private final CourseQueryApi courseQueryApi;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public LearningProfileAggregator(LearningSignalMapper learningSignalMapper,
                                     UserLearningProfileMapper userLearningProfileMapper,
                                     CourseQueryApi courseQueryApi,
                                     PlatformTransactionManager transactionManager,
                                     ObjectMapper objectMapper) {
        this.learningSignalMapper = learningSignalMapper;
        this.userLearningProfileMapper = userLearningProfileMapper;
        this.courseQueryApi = courseQueryApi;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.objectMapper = objectMapper;
    }

    @Async("applicationTaskExecutor")
    public void aggregateAsync(long userId) {
        try {
            processPending(200);
        } catch (RuntimeException e) {
            log.warn("学习画像异步聚合失败，等待重放：{}", e.getMessage());
        }
    }

    /**
     * 消费一批未聚合信号，返回成功处理条数；定时任务用于补偿重放。
     */
    public int processPending(int limit) {
        List<LearningSignal> signals = learningSignalMapper.selectList(new LambdaQueryWrapper<LearningSignal>()
                .eq(LearningSignal::getConsumed, 0)
                .orderByAsc(LearningSignal::getId)
                .last("LIMIT " + Math.max(1, limit)));
        int processed = 0;
        for (LearningSignal signal : signals) {
            Boolean applied = transactionTemplate.execute(status -> processOne(signal));
            if (Boolean.TRUE.equals(applied)) {
                processed++;
            }
        }
        return processed;
    }

    private boolean processOne(LearningSignal signal) {
        if (learningSignalMapper.markConsumed(signal.getId()) == 0) {
            return false;
        }
        // 行锁读改写，避免异步聚合与补偿任务并发丢更新（L-06）
        UserLearningProfile profile = userLearningProfileMapper.selectForUpdate(signal.getUserId());
        boolean exists = profile != null;
        if (profile == null) {
            profile = new UserLearningProfile();
            profile.setUserId(signal.getUserId());
            profile.setRecentCourseIds(new ArrayList<>());
            profile.setTagWeights(new LinkedHashMap<>());
            profile.setTotalStudySeconds(0L);
            profile.setCompletedCourseCount(0);
        }

        List<Long> recent = profile.getRecentCourseIds() == null
                ? new ArrayList<>() : new ArrayList<>(profile.getRecentCourseIds());
        recent.remove(signal.getCourseId());
        recent.add(0, signal.getCourseId());
        if (recent.size() > RECENT_COURSE_LIMIT) {
            recent = new ArrayList<>(recent.subList(0, RECENT_COURSE_LIMIT));
        }
        profile.setRecentCourseIds(recent);

        Map<String, Integer> tagWeights = profile.getTagWeights() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(profile.getTagWeights());
        try {
            CourseLearningInfo course = courseQueryApi.learningCourse(signal.getCourseId());
            int weight = signal.getWeight() == null ? 1 : signal.getWeight();
            if (course.tags() != null) {
                course.tags().forEach(tag -> tagWeights.merge(tag, weight, Integer::sum));
            }
        } catch (BizException e) {
            log.debug("画像聚合跳过不存在课程 courseId={}", signal.getCourseId());
        }
        profile.setTagWeights(tagWeights);

        int duration = extractDuration(signal.getPayload());
        if (duration > 0) {
            profile.setTotalStudySeconds((profile.getTotalStudySeconds() == null ? 0L : profile.getTotalStudySeconds()) + duration);
        }
        if (signal.getSignalType() == LearningSignalType.COURSE_COMPLETE) {
            profile.setCompletedCourseCount((profile.getCompletedCourseCount() == null ? 0 : profile.getCompletedCourseCount()) + 1);
        }
        LocalDateTime studiedAt = signal.getCreatedAt();
        if (studiedAt != null && (profile.getLastStudiedAt() == null || studiedAt.isAfter(profile.getLastStudiedAt()))) {
            profile.setLastStudiedAt(studiedAt);
        }
        if (exists) {
            userLearningProfileMapper.updateById(profile);
        } else {
            userLearningProfileMapper.insert(profile);
        }
        return true;
    }

    private int extractDuration(String payload) {
        if (payload == null || payload.isBlank()) {
            return 0;
        }
        try {
            Map<?, ?> map = objectMapper.readValue(payload, Map.class);
            Object value = map.get("durationSec");
            return value instanceof Number number ? number.intValue() : 0;
        } catch (Exception e) {
            log.debug("画像 payload 解析失败：{}", e.getMessage());
            return 0;
        }
    }
}

