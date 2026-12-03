package com.campuslearn.ai.config;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.client.InternalAiClientImpl;
import com.campuslearn.ai.client.InternalSigner;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * 业务侧 AI 适配层装配（M2 T2.3）。
 *
 * <p>RestClient 使用 JDK {@link HttpClient} + {@link JdkClientHttpRequestFactory}：
 * connect 超时由 HttpClient 承载、read 超时由 request factory 承载，均来自 {@code app.ai.*}，
 * 避免无限等待（契约 §8.5：connect 2s / read 5s）。
 *
 * <p>密钥缺失时<b>不阻断应用启动</b>（否则本地/测试环境没有 INTERNAL_SIGN_SECRET 就起不来）：
 * 客户端在真正发起调用时抛 {@link com.campuslearn.ai.exception.AiServiceUnavailableException}，
 * 由 T2.9 降级为兜底响应。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(InternalAiProperties.class)
public class InternalAiConfig {

    @Bean
    public InternalSigner internalSigner(InternalAiProperties properties) {
        InternalAiProperties.InternalSign sign = properties.internalSign();
        if (!sign.secret().isBlank()) {
            // 正常路径：始终用当前密钥 secret 签名；secret-next 仅由 ai-service 在轮换窗口内接受。
        } else if (!sign.secretNext().isBlank()) {
            log.warn("app.ai.internal-sign.secret 为空，双密钥轮换窗口内临时使用 secret-next 签名");
        } else {
            log.warn("app.ai.internal-sign.secret 未配置：AI 内部调用将直接降级"
                    + "（请注入 INTERNAL_SIGN_SECRET 环境变量，禁止硬编码）");
        }
        return new InternalSigner(sign.secret(), sign.secretNext(), properties.caller());
    }

    /**
     * 专用 RestClient：不注册到全局，避免与其它出站客户端互相影响；超时严格受控。
     */
    @Bean
    public RestClient internalAiRestClient(InternalAiProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(properties.readTimeoutMs()));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Bean
    public InternalAiClient internalAiClient(RestClient internalAiRestClient,
                                             InternalSigner internalSigner,
                                             ObjectMapper objectMapper,
                                             InternalAiProperties properties) {
        return new InternalAiClientImpl(internalAiRestClient, internalSigner, objectMapper, properties);
    }
}
