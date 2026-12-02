package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.learning.entity.LearningEnrollment;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 学习档案数据访问；固定加锁顺序：先 enrollment 后 chapter_progress。
 */
@Mapper
public interface LearningEnrollmentMapper extends BaseMapper<LearningEnrollment> {

    @Select("SELECT * FROM learning_enrollments WHERE user_id = #{userId} AND course_id = #{courseId} FOR UPDATE")
    LearningEnrollment selectForUpdate(@Param("userId") long userId, @Param("courseId") long courseId);

    /**
     * 课程学习概览聚合（P1）：学习人数/完成人数/平均进度/近 7 天活跃。
     */
    @Select("SELECT COUNT(*) AS learnerCount, "
            + "IFNULL(SUM(status = 'COMPLETED'), 0) AS completedLearnerCount, "
            + "IFNULL(ROUND(AVG(progress_percent)), 0) AS averageProgressPercent, "
            + "IFNULL(SUM(last_studied_at >= NOW() - INTERVAL 7 DAY), 0) AS last7dActiveLearnerCount "
            + "FROM learning_enrollments WHERE course_id = #{courseId}")
    Map<String, Object> selectOverview(@Param("courseId") long courseId);

    /**
     * 按课程批量重算章节统计快照（MAJ-06/D-L-19）：只统计**当前未删除章节**。
     *
     * <p>只更新 total/completed/progress_sum，不推导 COMPLETED（完成只能由 {@code reportProgress}
     * 的完成迁移写入，软删除不误置完成）；COMPLETED 档案仅在 finalize 时保留 100 进度。
     */
    @Update({"<script>",
            "UPDATE learning_enrollments e SET ",
            "e.total_chapters = #{totalChapters}, ",
            "e.completed_chapters = (SELECT COUNT(*) FROM learning_chapter_progress p ",
            "  WHERE p.user_id = e.user_id AND p.course_id = e.course_id AND p.status = 'COMPLETED'",
            "  AND p.chapter_id IN ",
            "  <foreach collection='chapterIds' item='chapterId' open='(' separator=',' close=')'>#{chapterId}</foreach>",
            "), ",
            "e.progress_sum = (SELECT IFNULL(SUM(p.progress_percent), 0) FROM learning_chapter_progress p ",
            "  WHERE p.user_id = e.user_id AND p.course_id = e.course_id",
            "  AND p.chapter_id IN ",
            "  <foreach collection='chapterIds' item='chapterId' open='(' separator=',' close=')'>#{chapterId}</foreach>",
            ") ",
            "WHERE e.course_id = #{courseId}",
            "</script>"})
    int recalculateChapterStats(@Param("courseId") long courseId,
                                @Param("totalChapters") int totalChapters,
                                @Param("chapterIds") List<Long> chapterIds);

    /**
     * 课程章节全部软删除后清零统计快照（MAJ-06）：COMPLETED 历史状态保留。
     */
    @Update("UPDATE learning_enrollments SET total_chapters = 0, completed_chapters = 0, progress_sum = 0 "
            + "WHERE course_id = #{courseId}")
    int clearChapterStats(@Param("courseId") long courseId);

    /**
     * 重算后基于新快照刷新 progress_percent/进度状态（只改非完成态；COMPLETED 不降级）。
     */
    @Update("UPDATE learning_enrollments SET "
            + "progress_percent = CASE WHEN status = 'COMPLETED' THEN 100 "
            + "  WHEN total_chapters = 0 THEN 0 "
            + "  ELSE LEAST(100, ROUND(progress_sum * 1.0 / total_chapters)) END, "
            + "status = CASE WHEN status = 'COMPLETED' THEN 'COMPLETED' "
            + "  WHEN progress_sum > 0 OR completed_chapters > 0 THEN 'IN_PROGRESS' "
            + "  ELSE 'NOT_STARTED' END "
            + "WHERE course_id = #{courseId}")
    int finalizeProgress(@Param("courseId") long courseId);
}
