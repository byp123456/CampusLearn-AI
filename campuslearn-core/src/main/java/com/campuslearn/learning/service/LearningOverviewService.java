package com.campuslearn.learning.service;

import com.campuslearn.common.api.PageResult;
import com.campuslearn.learning.vo.LearningOverviewVO;
import com.campuslearn.learning.vo.StudentProgressVO;

/**
 * 课程学习概览服务（P1，教师本人/运营/管理员）。
 */
public interface LearningOverviewService {

    LearningOverviewVO overview(long courseId);

    /**
     * 学生学习进度列表（分页/状态筛选，只读；教师本人/运营/管理员）。
     */
    PageResult<StudentProgressVO> students(long courseId, String status, int page, int pageSize);
}

