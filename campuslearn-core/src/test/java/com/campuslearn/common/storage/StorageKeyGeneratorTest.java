package com.campuslearn.common.storage;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class StorageKeyGeneratorTest {

    @Test
    void shouldGenerateDatePathAndUuidName() {
        String key = StorageKeyGenerator.generate(LocalDate.of(2026, 12, 1), "PNG");
        assertThat(key).matches("^26/12/01/[0-9a-f]{32}\\.png$");
    }

    @Test
    void shouldOmitDotWhenNoExtension() {
        String key = StorageKeyGenerator.generate(LocalDate.of(2026, 1, 2), "");
        assertThat(key).matches("^26/01/02/[0-9a-f]{32}$");
    }
}
