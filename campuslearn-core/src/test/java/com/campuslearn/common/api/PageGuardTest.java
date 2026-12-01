package com.campuslearn.common.api;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageGuardTest {

    @Test
    void shouldAcceptValidPagination() {
        assertThatCode(() -> PageGuard.validate(1, 10)).doesNotThrowAnyException();
        assertThatCode(() -> PageGuard.validate(100, 100)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectInvalidPageOrPageSize() {
        assertPaginationInvalid(() -> PageGuard.validate(0, 10));
        assertPaginationInvalid(() -> PageGuard.validate(1, 0));
        assertPaginationInvalid(() -> PageGuard.validate(1, 101));
    }

    @Test
    void shouldRejectDeepPagination() {
        assertPaginationInvalid(() -> PageGuard.validate(101, 100));
    }

    private void assertPaginationInvalid(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BizException.class)
                .satisfies(ex -> org.assertj.core.api.Assertions
                        .assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PAGINATION_INVALID));
    }
}
