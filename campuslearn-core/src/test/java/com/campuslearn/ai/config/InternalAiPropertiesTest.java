package com.campuslearn.ai.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code app.ai.*} 配置绑定测试：默认值、覆盖、双密钥与 RED-06（密钥只来自环境变量占位）。
 */
class InternalAiPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class);

    @Test
    void bindsContractDefaultsWhenPropertiesAbsent() {
        runner.run(context -> {
            InternalAiProperties props = context.getBean(InternalAiProperties.class);

            assertThat(props.baseUrl()).isEqualTo("http://127.0.0.1:8081");
            assertThat(props.connectTimeoutMs()).isEqualTo(2000);
            assertThat(props.readTimeoutMs()).isEqualTo(25_000);
            assertThat(props.caller()).isEqualTo("business-monolith");
            assertThat(props.signingConfigured()).isFalse();
            assertThat(props.effectiveSecret()).isEmpty();
        });
    }

    @Test
    void bindsConfiguredValuesAndTrimsBaseUrl() {
        runner.withPropertyValues(
                        "app.ai.base-url=http://127.0.0.1:9999/",
                        "app.ai.connect-timeout-ms=1111",
                        "app.ai.read-timeout-ms=2222",
                        "app.ai.caller=custom-caller",
                        "app.ai.internal-sign.secret=primary-secret",
                        "app.ai.internal-sign.secret-next=next-secret")
                .run(context -> {
                    InternalAiProperties props = context.getBean(InternalAiProperties.class);

                    assertThat(props.baseUrl()).isEqualTo("http://127.0.0.1:9999");
                    assertThat(props.connectTimeoutMs()).isEqualTo(1111);
                    assertThat(props.readTimeoutMs()).isEqualTo(2222);
                    assertThat(props.caller()).isEqualTo("custom-caller");
                    assertThat(props.internalSign().secret()).isEqualTo("primary-secret");
                    assertThat(props.internalSign().secretNext()).isEqualTo("next-secret");
                    assertThat(props.effectiveSecret()).isEqualTo("primary-secret");
                    assertThat(props.signingConfigured()).isTrue();
                });
    }

    @Test
    void fallsBackToSecretNextDuringKeyRotation() {
        runner.withPropertyValues(
                        "app.ai.internal-sign.secret=",
                        "app.ai.internal-sign.secret-next=next-secret")
                .run(context -> {
                    InternalAiProperties props = context.getBean(InternalAiProperties.class);

                    assertThat(props.effectiveSecret()).isEqualTo("next-secret");
                    assertThat(props.signingConfigured()).isTrue();
                });
    }

    @Test
    void normalizesInvalidTimeoutsAndBlankCaller() {
        runner.withPropertyValues(
                        "app.ai.connect-timeout-ms=0",
                        "app.ai.read-timeout-ms=-1",
                        "app.ai.caller= ")
                .run(context -> {
                    InternalAiProperties props = context.getBean(InternalAiProperties.class);

                    assertThat(props.connectTimeoutMs()).isEqualTo(2000);
                    assertThat(props.readTimeoutMs()).isEqualTo(25_000);
                    assertThat(props.caller()).isEqualTo("business-monolith");
                });
    }

    /**
     * R-2：运行期真正生效的默认值来自 {@code application.yml}（record 上的 {@code @DefaultValue}
     * 仅在该配置键完全缺失时兜底）。这里只把 application.yml 自身作为占位符来源完成绑定，
     * 避免外部 {@code AI_READ_TIMEOUT_MS} 环境变量干扰“默认值”断言。
     */
    @Test
    void shippedApplicationYmlDefaultsReadTimeoutTo25sCoveringModelLatency() throws Exception {
        List<PropertySource<?>> ymlSources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        assertThat(ymlSources).isNotEmpty();

        Binder binder = new Binder(
                ConfigurationPropertySources.from(ymlSources),
                new PropertySourcesPlaceholdersResolver(ymlSources));
        InternalAiProperties props = binder
                .bind("app.ai", Bindable.of(InternalAiProperties.class))
                .orElseThrow(() -> new IllegalStateException("application.yml 未绑定 app.ai.*"));

        // 25s 必须覆盖 ai-service 内部 DashScope read 20s + 兜底返回；真实模型实测 P50≈7s、P95≈12s
        assertThat(props.readTimeoutMs()).isEqualTo(25_000);
        assertThat(props.connectTimeoutMs()).isEqualTo(2_000);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(InternalAiProperties.class)
    static class TestConfig {
    }
}
