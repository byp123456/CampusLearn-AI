package com.campuslearn.config;

import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 仅测试 profile 生效：放行全部请求，避免 M0 冒烟测试被认证拦截。
 *
 * <p>真实安全链（{@link SecurityConfig}）仍被加载与测试覆盖（T1.7 安全测试）；
 * 本类只为复用同一 Spring 上下文时隔离授权策略。
 */
@Configuration
@Profile("test")
@ConditionalOnProperty(name = "app.test.security.permit-all", havingValue = "true", matchIfMissing = true)
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class TestSecurityConfig {

    @Bean
    public SecurityFilterChain testPermitAllFilterChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }
}

