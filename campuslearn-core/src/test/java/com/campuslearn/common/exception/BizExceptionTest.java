package com.campuslearn.common.exception;

import com.campuslearn.common.error.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BizExceptionTest {

    @Test
    void shouldCarryErrorCodeAndDefaultMessage() {
        BizException exception = new BizException(ErrorCode.DUPLICATE_REQUEST);

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_REQUEST);
        assertThat(exception.getMessage()).isEqualTo(ErrorCode.DUPLICATE_REQUEST.getDefaultMessage());
    }

    @Test
    void shouldCarryCustomMessage() {
        BizException exception = new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "课程已购买");

        assertThat(exception.getErrorCode().getCode()).isEqualTo(5001);
        assertThat(exception.getMessage()).isEqualTo("课程已购买");
    }
}
