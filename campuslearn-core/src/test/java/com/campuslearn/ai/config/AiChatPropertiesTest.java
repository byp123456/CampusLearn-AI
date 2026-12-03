package com.campuslearn.ai.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AiChatProperties} 单测（M2 T2.9）：默认值对齐契约（§1.7 限流 20/min、§8.3 热门 ≤5、
 * §8.5 熔断 50%/窗口 20/open 30s），非法配置回退默认值且不阻断启动。
 *
 * <p>R-2b（2026-12-03）：慢调用阈值 5s → 15s（真实答疑 P50≈7s/P95≈12s，避免慢调用误 OPEN）。
 */
class AiChatPropertiesTest {

    @Test
    @DisplayName("未配置/非法值 → 契约默认值（不阻断启动，配置可覆盖）")
    void invalidValuesFallBackToContractDefaults() {
        AiChatProperties properties = new AiChatProperties(0, 0, 0, -1, "   ", null, null);

        assertThat(properties.rateLimitPerMinute()).isEqualTo(20);
        assertThat(properties.rateLimitWindowSeconds()).isEqualTo(60);
        assertThat(properties.maxAccessibleCourses()).isEqualTo(100);
        assertThat(properties.hotCoursesSize()).isEqualTo(5);
        assertThat(properties.modelOrNull()).as("model 留空=交给 ai-service 默认配置").isNull();
        assertThat(properties.fallback().aiBusyAnswer()).isEqualTo(AiChatProperties.DEFAULT_AI_BUSY_ANSWER);

        AiChatProperties.CircuitBreaker circuitBreaker = properties.circuitBreaker();
        assertThat(circuitBreaker.failureRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.slidingWindowSize()).isEqualTo(20);
        assertThat(circuitBreaker.minimumNumberOfCalls()).isEqualTo(10);
        assertThat(circuitBreaker.openStateSeconds()).isEqualTo(30);
        assertThat(circuitBreaker.slowCallDurationMs()).isEqualTo(15_000);
        assertThat(circuitBreaker.slowCallRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.permittedCallsInHalfOpenState()).isEqualTo(3);
    }

    @Test
    @DisplayName("显式配置原样生效（含 model 覆写与兜底文案）")
    void explicitValuesAreKept() {
        AiChatProperties properties = new AiChatProperties(10, 30, 50, 3, "qwen-max",
                new AiChatProperties.Fallback("  服务繁忙，请稍后再试  "),
                new AiChatProperties.CircuitBreaker(60f, 10, 4, 5, 3000, 70f, 2));

        assertThat(properties.rateLimitPerMinute()).isEqualTo(10);
        assertThat(properties.rateLimitWindowSeconds()).isEqualTo(30);
        assertThat(properties.maxAccessibleCourses()).isEqualTo(50);
        assertThat(properties.hotCoursesSize()).isEqualTo(3);
        assertThat(properties.modelOrNull()).isEqualTo("qwen-max");
        assertThat(properties.fallback().aiBusyAnswer()).isEqualTo("服务繁忙，请稍后再试");
        assertThat(properties.circuitBreaker().minimumNumberOfCalls()).isEqualTo(4);
        assertThat(properties.circuitBreaker().openStateSeconds()).isEqualTo(5);
    }

    @Test
    @DisplayName("熔断参数边界：minimum 不超过窗口、open/慢调用非法值回退、半开调用数受窗口约束")
    void circuitBreakerBoundsAreClamped() {
        AiChatProperties.CircuitBreaker circuitBreaker =
                new AiChatProperties.CircuitBreaker(0f, 5, 50, 0, 0, 0f, 50);

        assertThat(circuitBreaker.failureRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.slidingWindowSize()).isEqualTo(5);
        assertThat(circuitBreaker.minimumNumberOfCalls()).isEqualTo(5);
        assertThat(circuitBreaker.openStateSeconds()).isEqualTo(30);
        assertThat(circuitBreaker.slowCallDurationMs()).isEqualTo(15_000);
        assertThat(circuitBreaker.slowCallRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.permittedCallsInHalfOpenState()).isEqualTo(3);
    }

    @Test
    @DisplayName("热门课程条数超硬上限/负数 → 回退默认 5；可访问课程上限 >200 → 默认 100")
    void bulkLimitsAreClamped() {
        AiChatProperties oversized = new AiChatProperties(20, 60, 9999, 999, "", null, null);
        assertThat(oversized.maxAccessibleCourses()).isEqualTo(100);
        assertThat(oversized.hotCoursesSize()).isEqualTo(5);

        AiChatProperties zeroHotCourses = new AiChatProperties(20, 60, 100, 0, "", null, null);
        assertThat(zeroHotCourses.hotCoursesSize()).as("0 = 关闭热门课程附件").isZero();
    }

    @Test
    @DisplayName("限流窗口超上限（>3600s）回退默认 60s，防止误配置导致长时间封禁")
    void rateLimitWindowIsClamped() {
        AiChatProperties properties = new AiChatProperties(20, 999_999, 100, 5, "", null, null);

        assertThat(properties.rateLimitWindowSeconds()).isEqualTo(60);
    }

    /**
     * R-2b：运行期真正生效的默认值来自随包 {@code application.yml}（record 上的 {@code @DefaultValue}
     * 仅在该配置键完全缺失时兜底）。这里只把 application.yml 自身作为占位符来源完成绑定，
     * 避免外部 {@code AI_CHAT_CB_SLOW_CALL_MS} 环境变量干扰“默认值”断言。
     */
    @Test
    @DisplayName("随包 application.yml：慢调用阈值默认 15000ms（须大于真实答疑 P50≈7s/P95≈12s）")
    void shippedApplicationYmlDefaultsSlowCallDurationTo15s() throws Exception {
        List<PropertySource<?>> ymlSources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        assertThat(ymlSources).isNotEmpty();

        Binder binder = new Binder(
                ConfigurationPropertySources.from(ymlSources),
                new PropertySourcesPlaceholdersResolver(ymlSources));
        AiChatProperties properties = binder
                .bind("app.ai.chat", Bindable.of(AiChatProperties.class))
                .orElseThrow(() -> new IllegalStateException("application.yml 未绑定 app.ai.chat.*"));

        AiChatProperties.CircuitBreaker circuitBreaker = properties.circuitBreaker();
        assertThat(circuitBreaker.slowCallDurationMs()).isEqualTo(15_000);
        // 其余契约口径不变：failureRate 50%、窗口 20、min 10、慢调用占比 50%、open 30s、半开 3
        assertThat(circuitBreaker.failureRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.slidingWindowSize()).isEqualTo(20);
        assertThat(circuitBreaker.minimumNumberOfCalls()).isEqualTo(10);
        assertThat(circuitBreaker.slowCallRateThreshold()).isEqualTo(50.0f);
        assertThat(circuitBreaker.openStateSeconds()).isEqualTo(30);
        assertThat(circuitBreaker.permittedCallsInHalfOpenState()).isEqualTo(3);
    }
}
