package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.learning.entity.LearningEnrollment;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
