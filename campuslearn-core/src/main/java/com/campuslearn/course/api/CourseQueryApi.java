package com.campuslearn.course.api;

/**
 * 课程模块对外查询接口（模块间只通过 Service 接口调用，AGENTS §3.1）。
 */
public interface CourseQueryApi {

    /**
     * 下单用最小课程视图：不存在 3001；未上架 3002。
     */
    CoursePurchaseInfo purchaseInfo(long courseId);
}
