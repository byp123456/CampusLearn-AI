package com.campuslearn.course.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.course.entity.CourseDocument;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程预览文档数据访问。
 */
@Mapper
public interface CourseDocumentMapper extends BaseMapper<CourseDocument> {
}
