package com.campuslearn.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.common.enums.LearningSignalType;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 画像 outbox 信号（表 {@code learning_signals}，同事务写，事务后异步聚合，D-L-04）。
 */
@Getter
@Setter
@TableName("learning_signals")
public class LearningSignal {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long courseId;

    private Long chapterId;

    private LearningSignalType signalType;

    private Integer weight;

    private String payload;

    private Integer consumed;

    private LocalDateTime createdAt;
}
