package com.campuslearn.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 扩展：注册管理端写操作限流拦截器（沿用 M1）、M2/M3 新接口限流（M4 T4.4）。
 *
 * <p>拦截器路径与阈值：
 * <ul>
 *   <li>{@code /api/v1/admin/**} 非 GET → 管理端写操作 30 次/分钟/用户（{@code AdminWriteRateLimitInterceptor}）；</li>
 *   <li>{@code /api/v1/recommendations} 与 {@code /api/v1/recommendations/**} → 推荐列表/埋点
 *       各 120 次/分钟/用户，独立令牌桶（{@code RecommendRateLimitInterceptor}）；</li>
 *   <li>{@code /api/v1/admin/ai/**} GET → 质量台/FAQ 读 120 次/分钟/用户（{@code AiAdminReadRateLimitInterceptor}）。</li>
 * </ul>
 * 阈值与窗口均由 {@code app.rate-limit.*} 配置（环境变量可覆盖），语义仍为 429/6001。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final AdminWriteRateLimitInterceptor adminWriteRateLimitInterceptor;
    private final RecommendRateLimitInterceptor recommendRateLimitInterceptor;
    private final AiAdminReadRateLimitInterceptor aiAdminReadRateLimitInterceptor;

    public WebMvcConfig(AdminWriteRateLimitInterceptor adminWriteRateLimitInterceptor,
                        RecommendRateLimitInterceptor recommendRateLimitInterceptor,
                        AiAdminReadRateLimitInterceptor aiAdminReadRateLimitInterceptor) {
        this.adminWriteRateLimitInterceptor = adminWriteRateLimitInterceptor;
        this.recommendRateLimitInterceptor = recommendRateLimitInterceptor;
        this.aiAdminReadRateLimitInterceptor = aiAdminReadRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminWriteRateLimitInterceptor).addPathPatterns("/api/v1/admin/**");
        registry.addInterceptor(aiAdminReadRateLimitInterceptor).addPathPatterns("/api/v1/admin/ai/**");
        registry.addInterceptor(recommendRateLimitInterceptor)
                .addPathPatterns("/api/v1/recommendations", "/api/v1/recommendations/**");
    }
}
