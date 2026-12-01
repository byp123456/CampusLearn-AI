package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.learning.entity.LearningChapterProgress;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 章节进度数据访问（唯一索引 + 行锁保证并发合并正确）。
 */
@Mapper
public interface LearningChapterProgressMapper extends BaseMapper<LearningChapterProgress> {

    @Select("SELECT * FROM learning_chapter_progress WHERE user_id = #{userId} AND chapter_id = #{chapterId} FOR UPDATE")
    LearningChapterProgress selectForUpdate(@Param("userId") long userId, @Param("chapterId") long chapterId);
}
