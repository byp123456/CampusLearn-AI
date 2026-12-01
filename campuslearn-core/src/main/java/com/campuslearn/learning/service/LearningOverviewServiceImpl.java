package com.campuslearn.learning.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.learning.vo.LearningOverviewVO;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 课程学习概览实现：教师仅本人课程，OPERATOR/ADMIN 全部（§19.8）。
 */
@Service
public class LearningOverviewServiceImpl implements LearningOverviewService {

    private final LearningEnrollmentMapper enrollmentMapper;
    private final CourseQueryApi courseQueryApi;

    public LearningOverviewServiceImpl(LearningEnrollmentMapper enrollmentMapper, CourseQueryApi courseQueryApi) {
        this.enrollmentMapper = enrollmentMapper;
        this.courseQueryApi = courseQueryApi;
    }

    @Override
    public LearningOverviewVO overview(long courseId) {
        var user = CurrentUser.get();
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        if (user.role() == Role.TEACHER && course.teacherId() != user.userId()) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能查看本人课程的学习概览");
        }
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Map<String, Object> row = enrollmentMapper.selectOverview(courseId);
        long learners = number(row, "learnerCount");
        long completed = number(row, "completedLearnerCount");
        long average = number(row, "averageProgressPercent");
        long active7d = number(row, "last7dActiveLearnerCount");
        int rate = learners == 0 ? 0 : (int) Math.round(completed * 100.0 / learners);
        return new LearningOverviewVO(courseId, learners, completed, rate, (int) average, active7d);
    }

    private long number(Map<String, Object> row, String key) {
        if (row == null) {
            return 0L;
        }
        Object value = row.get(key);
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
