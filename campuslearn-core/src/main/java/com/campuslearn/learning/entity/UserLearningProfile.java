package com.campuslearn.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用户学习画像（表 {@code user_learning_profiles}，M3 推荐只读；仅学习行为衍生数据）。
 */
@Getter
@Setter
@TableName(value = "user_learning_profiles", autoResultMap = true)
public class UserLearningProfile {

    @TableId(type = IdType.INPUT)
    private Long userId;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Long> recentCourseIds;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Integer> tagWeights;

    private Long totalStudySeconds;

    private Integer completedCourseCount;

    private LocalDateTime lastStudiedAt;
}
