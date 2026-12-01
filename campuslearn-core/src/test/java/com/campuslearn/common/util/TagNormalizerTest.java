package com.campuslearn.common.util;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TagNormalizerTest {

    @Test
    void shouldTrimLowercaseAndDeduplicate() {
        assertThat(TagNormalizer.normalize(List.of(" Java ", "JAVA", "Ai", "", "  ", "ai")))
                .containsExactly("java", "ai");
    }

    @Test
    void shouldReturnNullWhenInputNull() {
        assertThat(TagNormalizer.normalize(null)).isNull();
    }

    @Test
    void shouldAllowExactlyTenTags() {
        List<String> tags = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tags.add("tag" + i);
        }
        assertThat(TagNormalizer.normalize(tags)).hasSize(10);
    }

    @Test
    void shouldRejectMoreThanTenTags() {
        List<String> tags = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            tags.add("tag" + i);
        }
        assertThatThrownBy(() -> TagNormalizer.normalize(tags))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    @Test
    void shouldSkipNullElements() {
        assertThat(TagNormalizer.normalize(Arrays.asList("Java", null, "AI")))
                .containsExactly("java", "ai");
    }
}
