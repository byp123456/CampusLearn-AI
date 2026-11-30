package com.campuslearn.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 时区配置隔离测试：临时把 JVM 默认时区改为 UTC，验证配置确实能强制回到 Asia/Shanghai。
 * （仅断言 OS 默认值无法证明配置生效，G5 复审 N-4）
 */
class TimeZoneConfigTest {

    private TimeZone original;

    @BeforeEach
    void rememberDefaultTimeZone() {
        original = TimeZone.getDefault();
    }

    @AfterEach
    void restoreDefaultTimeZone() {
        TimeZone.setDefault(original);
    }

    @Test
    void shouldForceAsiaShanghaiEvenIfJvmDefaultIsUtc() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        assertThat(TimeZone.getDefault().toZoneId()).isEqualTo(ZoneId.of("UTC"));

        new TimeZoneConfig().initDefaultTimeZone();

        assertThat(TimeZone.getDefault().toZoneId()).isEqualTo(ZoneId.of("Asia/Shanghai"));
    }

    @Test
    void clockShouldUseServerZone() {
        assertThat(new TimeZoneConfig().serverClock().getZone())
                .isEqualTo(TimeZoneConfig.SERVER_ZONE);
    }
}
