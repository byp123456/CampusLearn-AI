package com.campuslearn.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定时任务开关：订单过期关单等本地任务（M1 单实例假设，写入 docs/spec/M1-business.md）。
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
