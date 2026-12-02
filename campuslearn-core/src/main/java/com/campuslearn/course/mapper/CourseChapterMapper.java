package com.campuslearn.course.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.course.entity.CourseChapter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 课程章节数据访问。
 */
@Mapper
public interface CourseChapterMapper extends BaseMapper<CourseChapter> {

    /**
     * 批量重排章节 sort_order（MAJ-01）：一条 UPDATE 完成 N 章排序，
     * {@code FIELD(id, id1, id2, ...)} 返回 1 起始的给定顺序。
     *
     * <p>调用方必须先校验请求 id 集合与课程未删除章节集合完全一致（数量 + 集合 + 无重复）。
     */
    @Update({"<script>",
            "UPDATE course_chapters SET sort_order = FIELD(id, ",
            "<foreach collection='chapterIds' item='chapterId' separator=','>#{chapterId}</foreach>",
            ") WHERE course_id = #{courseId} AND deleted = 0",
            "</script>"})
    int updateSortOrders(@Param("courseId") long courseId, @Param("chapterIds") List<Long> chapterIds);
}
