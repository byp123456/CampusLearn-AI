package com.campuslearn.learning.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.common.enums.EntitlementSource;
import com.campuslearn.common.enums.LearningStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 学习档案（表 {@code learning_enrollments}，一人一课一行；D-L-01 权益快照）。
 */
@Getter
@Setter
@TableName("learning_enrollments")
public class LearningEnrollment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long courseId;

    private EntitlementSource entitlementSource;

    private Long sourceOrderId;

    private Integer totalChapters;

    private Integer completedChapters;

    private Integer progressSum;

    private Integer progressPercent;

    private LearningStatus status;

    private Long lastChapterId;

    private LocalDateTime lastStudiedAt;

    private LocalDateTime completedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
