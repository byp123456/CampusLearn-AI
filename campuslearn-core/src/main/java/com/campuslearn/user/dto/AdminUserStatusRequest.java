package com.campuslearn.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 管理员变更用户状态入参（Implements.md §3.6）：冻结/注销必须 {@code confirm=true}。
 */
public record AdminUserStatusRequest(
        @NotBlank String status,
        @Size(max = 200) String reason,
        @NotNull Boolean confirm) {
}
