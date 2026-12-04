package com.campuslearn.recommend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 推荐模块配置装配（M3 T3.1）：{@code app.recommend.*} 业务参数绑定。
 *
 * <p>LLM 重排预算/熔断属 AI 适配层配置（{@code app.ai.recommend.*}），
 * 见 {@link com.campuslearn.ai.config.RecommendRerankConfig}，两者职责分离。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RecommendProperties.class)
public class RecommendConfig {
}
