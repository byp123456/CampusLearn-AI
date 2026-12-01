package com.campuslearn.common.error;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误码必须逐行对齐 {@code Implements.md} §14；本测试是契约的机械守门人。
 */
class ErrorCodeTest {

    @Test
    void shouldMatchContractCodeAndHttpMapping() {
        Map<Integer, Integer> expected = new LinkedHashMap<>();
        expected.put(0, 200);
        expected.put(1001, 400);
        expected.put(1002, 400);
        expected.put(7001, 500);
        expected.put(2001, 401);
        expected.put(2002, 403);
        expected.put(2003, 403);
        expected.put(3001, 404);
        expected.put(3002, 404);
        expected.put(3003, 403);
        expected.put(4001, 409);
        expected.put(4002, 409);
        expected.put(4003, 409);
        expected.put(5001, 422);
        expected.put(6001, 429);
        expected.put(2010, 401);
        expected.put(2011, 401);
        expected.put(2012, 403);
        expected.put(7002, 503);
        expected.put(7003, 503);

        assertThat(ErrorCode.values())
                .as("ErrorCode must cover exactly the contract table")
                .hasSize(expected.size());
        for (ErrorCode errorCode : ErrorCode.values()) {
            assertThat(expected)
                    .as("error code %s must be defined in contract", errorCode)
                    .containsKey(errorCode.getCode());
            assertThat(errorCode.getHttpStatus())
                    .as("http status of %s", errorCode)
                    .isEqualTo(expected.get(errorCode.getCode()));
            assertThat(errorCode.getDefaultMessage()).isNotBlank();
        }
    }

    @Test
    void codesMustBeUnique() {
        assertThat(ErrorCode.values())
                .extracting(ErrorCode::getCode)
                .doesNotHaveDuplicates();
    }
}

