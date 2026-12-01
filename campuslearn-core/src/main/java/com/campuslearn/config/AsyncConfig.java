package com.campuslearn.config;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;
import java.util.concurrent.Executor;

/**
 * 异步执行配置：Java 21 虚拟线程 + MDC(traceId) 跨线程传递。
 *
 * <p>红线：虚拟线程上的阻塞调用禁止用 {@code synchronized} 包裹（RED-07）；
 * 异步任务必须继承提交线程的 traceId，否则链路日志断裂。
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * 提交时快照 MDC，执行时恢复，结束后清理，避免线程池串味。
     */
    @Bean
    public TaskDecorator mdcTaskDecorator() {
        return runnable -> {
            Map<String, String> context = MDC.getCopyOfContextMap();
            return () -> {
                if (context == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(context);
                }
                try {
                    runnable.run();
                } finally {
                    MDC.clear();
                }
            };
        };
    }

    /**
     * 覆盖 Boot 默认的 applicationTaskExecutor，使用虚拟线程执行器。
     */
    @Bean(name = "applicationTaskExecutor")
    public Executor applicationTaskExecutor(TaskDecorator mdcTaskDecorator) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("campuslearn-async-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(mdcTaskDecorator);
        return executor;
    }
}

