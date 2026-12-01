package com.campuslearn.learning.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.campuslearn.learning.entity.UserLearningProfile;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户学习画像数据访问。
 */
@Mapper
public interface UserLearningProfileMapper extends BaseMapper<UserLearningProfile> {

    /**
     * 行锁读取画像，保证异步聚合 + 补偿任务并发时累加不丢更新（L-06）。
     */
    @Select("SELECT * FROM user_learning_profiles WHERE user_id = #{userId} FOR UPDATE")
    UserLearningProfile selectForUpdate(@Param("userId") long userId);
}

