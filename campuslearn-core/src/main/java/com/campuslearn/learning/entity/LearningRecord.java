package com.campuslearn.learning.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.common.enums.LearningRecordType;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 学习记录（表 {@code learning_records}，只增；{@code eventId} 唯一去重）。
 */
@Getter
@Setter
@TableName("learning_records")
public class LearningRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long courseId;

    private Long chapterId;

    private LearningRecordType recordType;

    private Integer progressPercent;

    private Integer durationSec;

    private String eventId;

    private LocalDateTime clientTs;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
