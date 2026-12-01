package com.campuslearn.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 更新资料入参（M1.6）：基础资料、用户名/邮箱、密码修改。
 *
 * <p>修改用户名/邮箱/密码时必须提供 {@code currentPassword} 校验；
 * 修改密码后服务端吊销全部会话，需要重新登录。
 */
public record UpdateProfileRequest(
        @Size(max = 32) String nickname,
        @Size(max = 512) String avatarUrl,
        @Size(max = 64) String major,
        @Size(max = 10, message = "兴趣标签最多 10 个") List<@Size(max = 16) String> interestTags,
        @Pattern(regexp = "^[a-zA-Z0-9_]{4,32}$", message = "用户名需 4–32 位字母/数字/下划线")
        String username,
        @Email(message = "邮箱格式非法") @Size(max = 128) String email,
        @Size(max = 64) String currentPassword,
        @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,64}$",
                message = "新密码需 8–64 位且包含大小写字母与数字") String newPassword,
        Integer version) {
}
