package com.campuslearn.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 管理员修改用户角色入参（M1.6）：高风险操作，必须二次确认。
 */
public record AdminUserRoleRequest(
        @NotBlank String role,
        @Size(max = 200) String reason,
        @NotNull Boolean confirm) {
}
