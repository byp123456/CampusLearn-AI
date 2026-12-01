package com.campuslearn.course.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.course.entity.CourseChapter;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程章节数据访问。
 */
@Mapper
public interface CourseChapterMapper extends BaseMapper<CourseChapter> {
}
