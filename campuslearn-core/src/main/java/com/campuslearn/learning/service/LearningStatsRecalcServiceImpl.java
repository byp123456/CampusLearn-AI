package com.campuslearn.learning.service;

import com.campuslearn.common.exception.BizException;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 章节集合变化后的学习档案统计重算实现（MAJ-06 / D-L-19）。
 *
 * <p>模块边界：章节清单经 {@code CourseQueryApi} 只读获取；重算 SQL 只触达 learning 自身表，
 * 不跨模块 JOIN。使用 {@code REQUIRES_NEW} 保证 AFTER_COMMIT 阶段有真正的新事务。
 */
@Slf4j
@Service
public class LearningStatsRecalcServiceImpl implements LearningStatsRecalcService {

    private final LearningEnrollmentMapper enrollmentMapper;
    private final CourseQueryApi courseQueryApi;

    public LearningStatsRecalcServiceImpl(LearningEnrollmentMapper enrollmentMapper,
                                          CourseQueryApi courseQueryApi) {
        this.enrollmentMapper = enrollmentMapper;
        this.courseQueryApi = courseQueryApi;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recalculateCourseEnrollments(long courseId) {
        CourseLearningInfo course;
        try {
            course = courseQueryApi.learningCourse(courseId);
        } catch (BizException e) {
            // 课程已不存在：无可重算对象
            log.debug("章节变化重算跳过：课程不存在 courseId={}", courseId);
            return;
        }
        List<Long> chapterIds = course.chapters() == null ? List.of()
                : course.chapters().stream().map(CourseLearningInfo.ChapterInfo::chapterId).toList();
        if (chapterIds.isEmpty()) {
            enrollmentMapper.clearChapterStats(courseId);
        } else {
            enrollmentMapper.recalculateChapterStats(courseId, chapterIds.size(), chapterIds);
        }
        enrollmentMapper.finalizeProgress(courseId);
        log.debug("章节变化后重算学习档案统计 courseId={} totalChapters={}", courseId, chapterIds.size());
    }
}
