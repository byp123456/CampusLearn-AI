package com.campuslearn.course.cache;

import com.campuslearn.course.vo.CourseDetailVO;

import java.util.Optional;

/**
 * 课程详情缓存抽象（cache-aside）。实现可为 Redis；服务层只依赖接口便于单测。
 */
public interface CourseCache {

    Optional<CourseDetailVO> getDetail(long courseId);

    void putDetail(CourseDetailVO detail);

    void evictDetail(long courseId);
}
