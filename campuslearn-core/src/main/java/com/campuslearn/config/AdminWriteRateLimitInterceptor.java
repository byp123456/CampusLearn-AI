package com.campuslearn.config;

import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 管理端写操作限流拦截器（30 次/分钟/用户，令牌桶）。
 */
@Component
public class AdminWriteRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;

    public AdminWriteRateLimitInterceptor(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }
        if (CurrentUser.optional().isPresent()) {
            rateLimitService.checkAdminWrite(CurrentUser.id());
        }
        return true;
    }
}
