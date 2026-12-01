package com.campuslearn.course.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.course.entity.Course;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程数据访问（MyBatis-Plus CRUD；复杂筛选在 Wrapper 中表达）。
 */
@Mapper
public interface CourseMapper extends BaseMapper<Course> {
}
