package com.campuslearn.ai.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * T2.6 测试装配：用确定性 Fake {@link TestChatModel} 覆盖 DashScope ChatModel。
 *
 * <p>{@code @Primary} 保证在真实 DashScope 自动配置存在时仍注入 Fake（测试禁止外网调用）；
 * 通过 {@code @Import(FakeChatTestConfig.class)} 仅在答疑编排相关测试上下文启用，
 * 不影响 T2.1–T2.5 已有测试的上下文。
 */
@TestConfiguration
public class FakeChatTestConfig {

    @Bean
    @Primary
    public TestChatModel testChatModel() {
        return new TestChatModel();
    }
}
