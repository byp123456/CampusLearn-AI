package com.campuslearn.course.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import com.campuslearn.course.entity.Course;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程数据访问（MyBatis-Plus CRUD；复杂筛选在 Wrapper 中表达）。
 */
@Mapper
public interface CourseMapper extends BaseMapper<Course> {

    /**
     * 学习人数 +1（开通学习后调用；student_count 为冗余统计列，V8 已按档案数校准）。
     */
    @Update("UPDATE courses SET student_count = student_count + 1 WHERE id = #{courseId}")
    int incrementStudentCount(@Param("courseId") long courseId);
}

