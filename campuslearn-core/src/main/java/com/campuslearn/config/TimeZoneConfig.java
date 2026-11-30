package com.campuslearn.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;
import java.util.TimeZone;

/**
 * 服务端时区固定为 {@code Asia/Shanghai}（Implements.md §1.9）。
 *
 * <p>{@code spring.jackson.time-zone} 只影响 {@code java.util.Date} 等类型，不能保证 JVM 默认时区；
 * 这里统一设置 JVM 默认时区，并暴露带时区的 {@link Clock} 供业务使用。
 */
@Configuration
public class TimeZoneConfig {

    public static final ZoneId SERVER_ZONE = ZoneId.of("Asia/Shanghai");

    @PostConstruct
    void initDefaultTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(SERVER_ZONE));
    }

    @Bean
    public Clock serverClock() {
        return Clock.system(SERVER_ZONE);
    }
}
