package com.campuslearn.common.audit.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 审计日志实体（表 {@code audit_logs}，Implements.md §13）：只增不改，保留 ≥180 天。
 */
@Getter
@Setter
@TableName("audit_logs")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long actorId;

    private String actorRole;

    private String action;

    private String targetType;

    private String targetId;

    private String beforeHash;

    private String afterHash;

    private String result;

    /** 脱敏网段，不含完整 IP。 */
    private String ip;

    private String userAgent;

    private String traceId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
