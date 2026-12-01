package com.campuslearn.user.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户实体（表 {@code users}）。禁止直接出 Controller；对外一律 {@code UserVO}（AGENTS §5.5）。
 */
@Getter
@Setter
@TableName(value = "users", autoResultMap = true)
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String email;

    /** BCrypt 哈希，任何日志/响应不得出现。 */
    private String passwordHash;

    private LocalDateTime passwordChangedAt;

    private String nickname;

    private String avatarUrl;

    /** 仅存脱敏值（D-M1-04）。 */
    private String phone;

    private Role role;

    private String major;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> interestTags;

    private UserStatus status;

    @Version
    private Integer version;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}

