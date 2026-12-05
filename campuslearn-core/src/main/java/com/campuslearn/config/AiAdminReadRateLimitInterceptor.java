package com.campuslearn.config;

import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * AI 质量台 / FAQ 管理读操作限流拦截器（M4 T4.4，{@code Implements.md} §9.1/§9.2/§9.4）。
 *
 * <p>只判读操作（GET/HEAD）：默认 120 次/分钟/用户（可配），比管理端写操作 30 次/分钟更宽；
 * 写操作由 {@link AdminWriteRateLimitInterceptor}（{@code /api/v1/admin/**} 非 GET）按更严阈值判限，
 * 使「读较宽、写更严」的语义可机械验证。
 *
 * <p>超阈值 → 429/6001 + Retry-After/X-RateLimit-*（全局异常处理器统一映射）。
 */
@Component
public class AiAdminReadRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;

    public AiAdminReadRateLimitInterceptor(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return true;
        }
        CurrentUser.optional().ifPresent(user -> rateLimitService.checkAiAdminRead(user.userId()));
        return true;
    }
}
