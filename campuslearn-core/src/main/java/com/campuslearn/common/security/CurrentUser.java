package com.campuslearn.common.security;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * 当前登录用户读取工具。未登录时抛 401/2001，避免 Controller 直接读 SecurityContext。
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UserPrincipal get() {
        return optional().orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED));
    }

    /**
     * 允许匿名场景（如公开课程详情）读取登录用户；未登录返回 empty。
     */
    public static Optional<UserPrincipal> optional() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            return Optional.empty();
        }
        return Optional.of(principal);
    }

    public static long id() {
        return get().userId();
    }

    public static Role role() {
        return get().role();
    }
}
