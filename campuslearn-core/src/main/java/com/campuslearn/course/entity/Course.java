package com.campuslearn.course.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Difficulty;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程实体（表 {@code courses}）。禁止出 Controller，对外一律 VO（AGENTS §5.5）。
 */
@Getter
@Setter
@TableName(value = "courses", autoResultMap = true)
public class Course {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    private String description;

    private String coverUrl;

    private Long teacherId;

    private String category;

    private String major;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> tags;

    private Difficulty difficulty;

    /** 单位：分。 */
    private Integer priceCent;

    private Integer studentCount;

    private CourseStatus status;

    @Version
    private Integer version;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
