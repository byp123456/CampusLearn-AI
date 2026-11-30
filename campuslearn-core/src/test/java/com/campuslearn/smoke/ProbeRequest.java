package com.campuslearn.smoke;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 仅测试用的校验入参：覆盖普通字段、邮箱（敏感）、密码（敏感）。
 */
public record ProbeRequest(
        @NotBlank String name,
        @NotBlank @Email String email,
        @NotBlank @Size(min = 8) String password) {
}
