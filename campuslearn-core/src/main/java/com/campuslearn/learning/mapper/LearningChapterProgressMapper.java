package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.learning.entity.LearningChapterProgress;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 章节进度数据访问（唯一索引 + 行锁保证并发合并正确）。
 */
@Mapper
public interface LearningChapterProgressMapper extends BaseMapper<LearningChapterProgress> {

    @Select("SELECT * FROM learning_chapter_progress WHERE user_id = #{userId} AND chapter_id = #{chapterId} FOR UPDATE")
    LearningChapterProgress selectForUpdate(@Param("userId") long userId, @Param("chapterId") long chapterId);

    /**
     * 批量聚合一页学生的「当前未删除章节」进度（MAJ-06：students 读路径一次聚合，避免 N+1）。
     *
     * @param chapterIds 当前未删除章节 id（必须非空，调用方保证）
     * @param userIds    本页学生 id（必须非空）
     * @return 每行 {@code userId/completedChapters/progressSum}
     */
    @Select({"<script>",
            "SELECT p.user_id AS userId, ",
            "SUM(CASE WHEN p.status = 'COMPLETED' THEN 1 ELSE 0 END) AS completedChapters, ",
            "IFNULL(SUM(p.progress_percent), 0) AS progressSum ",
            "FROM learning_chapter_progress p ",
            "WHERE p.course_id = #{courseId} AND p.chapter_id IN ",
            "<foreach collection='chapterIds' item='chapterId' open='(' separator=',' close=')'>#{chapterId}</foreach>",
            " AND p.user_id IN ",
            "<foreach collection='userIds' item='userId' open='(' separator=',' close=')'>#{userId}</foreach>",
            " GROUP BY p.user_id",
            "</script>"})
    List<Map<String, Object>> selectChapterAggregates(@Param("courseId") long courseId,
                                                      @Param("chapterIds") Collection<Long> chapterIds,
                                                      @Param("userIds") Collection<Long> userIds);
}
