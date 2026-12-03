package com.campuslearn.ai.config;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.client.InternalAiClientImpl;
import com.campuslearn.ai.client.InternalSigner;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 业务侧 AI 客户端装配测试：不启动 ai-service，只验证 Bean 装配与"密钥缺失不阻断启动"。
 */
class InternalAiConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(InternalAiConfig.class);

    @Test
    void exposesSignerClientAndRestClientBeans() {
        runner.withPropertyValues(
                        "app.ai.base-url=http://127.0.0.1:18081",
                        "app.ai.connect-timeout-ms=1500",
                        "app.ai.read-timeout-ms=4500",
                        "app.ai.internal-sign.secret=unit-secret")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(InternalAiProperties.class);
                    assertThat(context).hasSingleBean(InternalSigner.class);
                    assertThat(context).hasSingleBean(InternalAiClient.class);
                    assertThat(context).hasSingleBean(RestClient.class);

                    assertThat(context.getBean(InternalAiClient.class))
                            .isInstanceOf(InternalAiClientImpl.class);
                    assertThat(context.getBean(InternalAiProperties.class).connectTimeoutMs()).isEqualTo(1500);
                    assertThat(context.getBean(InternalAiProperties.class).readTimeoutMs()).isEqualTo(4500);
                    assertThat(context.getBean(InternalSigner.class).configured()).isTrue();
                });
    }

    @Test
    void startsWithoutSigningSecretSoChatCanDegradeInsteadOfFailingStartup() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(InternalSigner.class);
            assertThat(context.getBean(InternalSigner.class).configured()).isFalse();
        });
    }
}
