package com.campuslearn.common.file.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 文件元数据（表 {@code files}）：OSS 对象 key、公开 URL、业务类型与上传者。
 */
@Getter
@Setter
@TableName("files")
public class FileRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String fileKey;

    private String url;

    private String originalName;

    private String contentType;

    private Long sizeBytes;

    private String bizType;

    private Long uploaderId;

    private String sha256;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
