package com.campuslearn.order.service;

import com.campuslearn.order.vo.CourseSalesStatsVO;

/**
 * 教师端课程销售统计服务。
 */
public interface CourseSalesService {

    CourseSalesStatsVO stats(long courseId);
}
