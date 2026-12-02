package com.campuslearn.course.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 课程预览文档（表 {@code course_documents}）：M2 的 RAG 知识库直接复用。
 */
@Getter
@Setter
@TableName("course_documents")
public class CourseDocument {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long fileId;

    private String title;

    private Integer sortOrder;

    private Boolean freePreview;

    private Long uploaderId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}

