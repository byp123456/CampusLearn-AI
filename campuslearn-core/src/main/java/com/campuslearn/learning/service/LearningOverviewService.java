package com.campuslearn.learning.service;

import com.campuslearn.learning.vo.LearningOverviewVO;

/**
 * 课程学习概览服务（P1，教师本人/运营/管理员）。
 */
public interface LearningOverviewService {

    LearningOverviewVO overview(long courseId);
}
