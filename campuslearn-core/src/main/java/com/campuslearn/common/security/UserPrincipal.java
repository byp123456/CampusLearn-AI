package com.campuslearn.common.security;

import com.campuslearn.common.enums.Role;

import java.security.Principal;

/**
 * 登录用户主体（放在 SecurityContext 中）。只存必要字段，不持有密码等敏感信息。
 */
public record UserPrincipal(long userId, Role role) implements Principal {

    @Override
    public String getName() {
        return String.valueOf(userId);
    }
}
