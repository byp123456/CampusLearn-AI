package com.campuslearn.config;

import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 推荐 / 埋点公网接口限流拦截器（M4 T4.4，{@code Implements.md} §1.7/§7.1/§7.2）：
 * <ul>
 *   <li>{@code GET /api/v1/recommendations}：用户维度令牌桶，默认 120 次/分钟（可配）；</li>
 *   <li>{@code POST /api/v1/recommendations/events}：用户维度令牌桶，默认 120 次/分钟（可配，独立 key）；</li>
 *   <li>超阈值 → 全局异常处理器 429/6001 + Retry-After/X-RateLimit-*；</li>
 *   <li>匿名请求不在此判限：安全链先返回 401/2001（避免限流 key 落入 IP 维度）。</li>
 * </ul>
 */
@Component
public class RecommendRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;

    public RecommendRateLimitInterceptor(RateLimitService rateLimitService) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method)) {
            return true;
        }
        CurrentUser.optional().ifPresent(user -> {
            if ("GET".equalsIgnoreCase(method)) {
                rateLimitService.checkRecommendList(user.userId());
            } else if ("POST".equalsIgnoreCase(method)) {
                rateLimitService.checkRecommendEvents(user.userId());
            }
        });
        return true;
    }
}
