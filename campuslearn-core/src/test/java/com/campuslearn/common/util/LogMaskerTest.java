package com.campuslearn.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LogMaskerTest {

    @Test
    void shouldMaskPhone() {
        assertThat(LogMasker.maskPhone("13812345678")).isEqualTo("138****5678");
        assertThat(LogMasker.maskPhone(null)).isNull();
        assertThat(LogMasker.maskPhone("123")).isEqualTo("***");
    }

    @Test
    void shouldMaskEmail() {
        assertThat(LogMasker.maskEmail("alice@example.com")).isEqualTo("al***@example.com");
        assertThat(LogMasker.maskEmail("a@example.com")).isEqualTo("a***@example.com");
        assertThat(LogMasker.maskEmail("bad-email")).isEqualTo("***");
        assertThat(LogMasker.maskEmail(null)).isNull();
    }

    @Test
    void shouldMaskIdCard() {
        assertThat(LogMasker.maskIdCard("110101199001011234")).isEqualTo("110101********1234");
        assertThat(LogMasker.maskIdCard("123")).isEqualTo("***");
    }

    @Test
    void shouldAutoDetectSensitiveValue() {
        assertThat(LogMasker.mask("13812345678")).isEqualTo("138****5678");
        assertThat(LogMasker.mask("alice@example.com")).isEqualTo("al***@example.com");
        assertThat(LogMasker.mask("普通文本")).isEqualTo("普通文本");
        assertThat(LogMasker.mask(null)).isNull();
        assertThat(LogMasker.mask("")).isEmpty();
    }
}
