package com.campuslearn.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 时间字段序列化契约（Implements.md §1.9）：ISO-8601 且带偏移，不返回本地化字符串。
 */
@SpringBootTest
@ActiveProfiles("test")
class JacksonTimeTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void offsetDateTimeShouldKeepTimezoneOffset() throws Exception {
        TimePayload payload = new TimePayload(OffsetDateTime.parse("2026-11-30T10:00:00+08:00"));

        String json = objectMapper.writeValueAsString(payload);

        assertThat(json).contains("2026-11-30T10:00:00+08:00");
        assertThat(json).doesNotContain("2026-11-30T02:00:00Z");
    }

    private record TimePayload(OffsetDateTime time) {
    }
}

