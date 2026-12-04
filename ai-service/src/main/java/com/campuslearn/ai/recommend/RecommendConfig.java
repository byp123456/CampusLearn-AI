package com.campuslearn.ai.recommend;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 推荐重排装配（M3 T3.6）：绑定 {@code app.ai.recommend.*}。
 *
 * <p>熔断实例 {@code dashscope-rerank} 由 {@code resilience4j.circuitbreaker.instances} 声明
 * （application.yml，独立于答疑的 {@code dashscope-chat}）。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RecommendProperties.class)
public class RecommendConfig {
}
