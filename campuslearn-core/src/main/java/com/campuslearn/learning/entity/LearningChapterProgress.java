package com.campuslearn.learning.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.common.enums.LearningStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 章节进度（表 {@code learning_chapter_progress}）：唯一索引 + 服务端单调合并（D-L-02）。
 */
@Getter
@Setter
@TableName("learning_chapter_progress")
public class LearningChapterProgress {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long courseId;

    private Long chapterId;

    private Integer progressPercent;

    private LearningStatus status;

    private Integer lastPositionSec;

    private Long studiedSeconds;

    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    private LocalDateTime lastStudiedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
