package com.campuslearn.order.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.order.mapper.OrderMapper;
import com.campuslearn.order.vo.CourseSalesStatsVO;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 教师端课程销售统计（只读）：教师仅本人课程，OPERATOR/ADMIN 全部。
 */
@Service
public class CourseSalesServiceImpl implements CourseSalesService {

    private final OrderMapper orderMapper;
    private final CourseQueryApi courseQueryApi;

    public CourseSalesServiceImpl(OrderMapper orderMapper, CourseQueryApi courseQueryApi) {
        this.orderMapper = orderMapper;
        this.courseQueryApi = courseQueryApi;
    }

    @Override
    public CourseSalesStatsVO stats(long courseId) {
        var user = CurrentUser.get();
        CourseLearningInfo course = courseQueryApi.learningCourse(courseId);
        if (user.role() == Role.TEACHER && course.teacherId() != user.userId()) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能查看本人课程的销售统计");
        }
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Map<String, Object> row = orderMapper.selectSalesStats(courseId);
        long paidCount = number(row, "paidOrderCount");
        long paidAmount = number(row, "paidAmountCent");
        long refunded = number(row, "refundedOrderCount");
        return new CourseSalesStatsVO(courseId, paidCount, paidAmount, refunded);
    }

    private long number(Map<String, Object> row, String key) {
        if (row == null) {
            return 0L;
        }
        Object value = row.get(key);
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
