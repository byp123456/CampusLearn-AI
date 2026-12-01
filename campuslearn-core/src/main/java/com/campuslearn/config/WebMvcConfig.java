package com.campuslearn.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 扩展：注册管理端写操作限流拦截器。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final AdminWriteRateLimitInterceptor adminWriteRateLimitInterceptor;

    public WebMvcConfig(AdminWriteRateLimitInterceptor adminWriteRateLimitInterceptor) {
        this.adminWriteRateLimitInterceptor = adminWriteRateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminWriteRateLimitInterceptor).addPathPatterns("/api/v1/admin/**");
    }
}
