package com.campuslearn.config;

import com.campuslearn.common.trace.TraceIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ApplicationContextTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Environment environment;

    @Test
    void virtualThreadsShouldBeEnabledByConfiguration() {
        assertThat(environment.getProperty("spring.threads.virtual.enabled", Boolean.class)).isTrue();
    }

    @Test
    void applicationTaskExecutorShouldBeVirtualThreadExecutor() {
        Executor executor = context.getBean("applicationTaskExecutor", Executor.class);

        assertThat(executor).isInstanceOf(SimpleAsyncTaskExecutor.class);
    }

    @Test
    void traceIdFilterShouldBeRegisteredOnce() {
        assertThat(context.getBeansOfType(TraceIdFilter.class)).hasSize(1);
    }

    @Test
    void defaultTimeZoneShouldBeAsiaShanghai() {
        assertThat(java.util.TimeZone.getDefault().toZoneId())
                .isEqualTo(java.time.ZoneId.of("Asia/Shanghai"));
    }
}

