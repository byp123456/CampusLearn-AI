package com.campuslearn.common.trace;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TraceContextTest {

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    void shouldReuseValidIncomingTraceId() {
        assertThat(TraceContext.normalizeOrGenerate("abcdef1234567890")).isEqualTo("abcdef1234567890");
    }

    @Test
    void shouldGenerateTraceIdWhenIncomingInvalidOrMissing() {
        assertThat(TraceContext.normalizeOrGenerate(null)).matches("^[0-9a-f]{16}$");
        assertThat(TraceContext.normalizeOrGenerate("")).matches("^[0-9a-f]{16}$");
        assertThat(TraceContext.normalizeOrGenerate("bad trace id!")).matches("^[0-9a-f]{16}$");
    }

    @Test
    void shouldExposeAndClearCurrentTraceId() {
        assertThat(TraceContext.currentTraceId()).isNull();

        TraceContext.set("0123456789abcdef");
        assertThat(TraceContext.currentTraceId()).isEqualTo("0123456789abcdef");

        TraceContext.clear();
        assertThat(TraceContext.currentTraceId()).isNull();
    }
}
