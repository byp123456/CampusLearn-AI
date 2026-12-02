package com.campuslearn.order.vo;

/**
 * 教师端课程销售统计（只读，D-L-14）。
 */
public record CourseSalesStatsVO(
        long courseId,
        long paidOrderCount,
        long paidAmountCent,
        long refundedOrderCount) {
}
