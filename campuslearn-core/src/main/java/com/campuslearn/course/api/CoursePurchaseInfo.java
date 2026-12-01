package com.campuslearn.course.api;

/**
 * 课程购买信息（跨模块最小视图）：下单时冻结快照与金额校验使用。
 */
public record CoursePurchaseInfo(long courseId, String title, int priceCent, String status) {
}
