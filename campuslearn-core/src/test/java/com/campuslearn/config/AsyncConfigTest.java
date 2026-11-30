package com.campuslearn.config;

import com.campuslearn.common.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncConfigTest {

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    void shouldUseVirtualThreadExecutor() {
        AsyncConfig config = new AsyncConfig();
        var executor = config.applicationTaskExecutor(config.mdcTaskDecorator());

        assertThat(executor).isInstanceOf(SimpleAsyncTaskExecutor.class);
    }

    @Test
    void shouldExecuteTasksOnVirtualThreads() throws Exception {
        AsyncConfig config = new AsyncConfig();
        var executor = (SimpleAsyncTaskExecutor) config.applicationTaskExecutor(config.mdcTaskDecorator());

        var future = executor.submit(() -> Thread.currentThread().isVirtual());

        assertThat(future.get(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void shouldPropagateTraceIdIntoAsyncTask() throws Exception {
        AsyncConfig config = new AsyncConfig();
        TaskDecorator decorator = config.mdcTaskDecorator();
        var executor = (SimpleAsyncTaskExecutor) config.applicationTaskExecutor(decorator);

        TraceContext.set("0123456789abcdef");
        AtomicReference<String> traceIdInTask = new AtomicReference<>();
        var future = executor.submit(() -> traceIdInTask.set(TraceContext.currentTraceId()));
        future.get(5, TimeUnit.SECONDS);

        assertThat(traceIdInTask.get()).isEqualTo("0123456789abcdef");
        assertThat(TraceContext.currentTraceId()).isEqualTo("0123456789abcdef");
    }
}
