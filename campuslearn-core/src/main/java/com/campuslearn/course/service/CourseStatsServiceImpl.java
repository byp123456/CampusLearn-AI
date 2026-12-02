package com.campuslearn.course.service;

import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.course.api.CourseStatsApi;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.mapper.CourseMapper;
import org.springframework.stereotype.Service;

/**
 * 课程统计写实现：学习人数以学习档案数为准（V8 已回填历史值）。
 *
 * <p>BLK-03：{@code student_count} 递增后必须在**事务提交后**失效课程详情缓存，
 * 否则公开 {@code GET /courses/{id}} 最长 300s 返回旧学习人数。这里通过
 * {@link AfterCommitRunner} 把失效动作绑定到当前事务（含 learning 的 REQUIRES_NEW 事务）。
 */
@Service
public class CourseStatsServiceImpl implements CourseStatsApi {

    private final CourseMapper courseMapper;
    private final CourseCache courseCache;

    public CourseStatsServiceImpl(CourseMapper courseMapper, CourseCache courseCache) {
        this.courseMapper = courseMapper;
        this.courseCache = courseCache;
    }

    @Override
    public void incrementStudentCount(long courseId) {
        courseMapper.incrementStudentCount(courseId);
        AfterCommitRunner.run(() -> courseCache.evictDetail(courseId));
    }
}
