package com.campuslearn.ai.config;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.sync.RagSyncDispatcher;
import com.campuslearn.ai.sync.RagSyncProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RAG 同步钩子异步执行装配（M2 G5 MAJ-03）。
 *
 * <p>与 {@link InternalAiConfig} 分离：同步钩子使用<b>独立的有界线程池 + 单次调用超时</b>，
 * 不复用业务请求线程，也不影响答疑链路共享的 25s 读超时客户端语义。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RagSyncProperties.class)
public class RagSyncConfig {

    @Bean(destroyMethod = "close")
    public RagSyncDispatcher ragSyncDispatcher(InternalAiClient internalAiClient,
                                               RagSyncProperties properties) {
        return new RagSyncDispatcher(internalAiClient, properties);
    }
}
