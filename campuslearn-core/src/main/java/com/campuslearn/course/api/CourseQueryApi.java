package com.campuslearn.course.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 课程模块对外查询接口（模块间只通过 Service 接口调用，AGENTS §3.1）。
 */
public interface CourseQueryApi {

    /**
     * 下单用最小课程视图：不存在 3001；未上架 3002。
     */
    CoursePurchaseInfo purchaseInfo(long courseId);

    /**
     * 学习模块课程视图：课程 + 章节 + 标签；不存在 3001。
     */
    CourseLearningInfo learningCourse(long courseId);

    /**
     * 批量课程摘要（我的学习列表补标题/封面，避免 N+1）。
     */
    Map<Long, CourseBrief> courseBriefs(Collection<Long> courseIds);

    /**
     * 批量章节信息（学习记录补章节标题，避免 N+1）。
     */
    Map<Long, CourseLearningInfo.ChapterInfo> chaptersByIds(Collection<Long> chapterIds);

    /**
     * 热门上架课程（按学习人数降序；M2 AI 降级兜底用，≤5 条典型）。
     *
     * <p>只返回 {@code ON_SHELF} 课程，走 {@code idx_courses_status_hot(status, student_count)}；
     * 供业务侧降级响应附 {@code hotCourses[]}，不暴露给未登录用户。
     *
     * @param limit 条数（&gt;0；服务端另按硬上限收敛，避免全表返回）
     */
    List<CourseBrief> hotCourses(int limit);
}
