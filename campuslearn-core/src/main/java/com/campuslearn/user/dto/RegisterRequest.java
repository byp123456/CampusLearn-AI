package com.campuslearn.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 注册入参（Implements.md §3.1）。密码复杂度：8–64 且含大小写与数字。
 */
public record RegisterRequest(
        @NotBlank
        @Pattern(regexp = "^[a-zA-Z0-9_]{4,32}$", message = "用户名需 4–32 位字母/数字/下划线")
        String username,

        @NotBlank
        @Email(message = "邮箱格式非法")
        @Size(max = 128)
        String email,

        @NotBlank
        @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,64}$",
                message = "密码需 8–64 位且包含大小写字母与数字")
        String password,

        @Size(max = 32)
        String nickname,

        @Size(max = 64)
        String major,

        @Size(max = 10, message = "兴趣标签最多 10 个")
        List<@Size(max = 16, message = "单个标签不超过 16 字符") String> interestTags) {
}
