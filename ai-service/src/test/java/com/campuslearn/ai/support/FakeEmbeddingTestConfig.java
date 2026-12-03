package com.campuslearn.ai.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * T2.4 测试装配：用确定性 Fake {@link TestEmbeddingModel} 覆盖 DashScope EmbeddingModel。
 *
 * <p>{@code @Primary} 保证在真实 DashScope 自动配置存在时仍注入 Fake（测试禁止外网调用）；
 * 通过 {@code @Import(FakeEmbeddingTestConfig.class)} 仅在入库相关测试上下文启用，
 * 不影响 T2.1/T2.2 已有测试的上下文。
 */
@TestConfiguration
public class FakeEmbeddingTestConfig {

    @Bean
    @Primary
    public TestEmbeddingModel testEmbeddingModel() {
        return new TestEmbeddingModel();
    }
}
