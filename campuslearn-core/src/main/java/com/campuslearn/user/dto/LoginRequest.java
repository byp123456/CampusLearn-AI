package com.campuslearn.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 登录入参：账号 = 用户名或邮箱（Implements.md §3.2）。
 */
public record LoginRequest(
        @NotBlank String account,
        @NotBlank String password) {
}
