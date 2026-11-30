package com.campuslearn.common.api;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        TraceContext.set("abc123def4567890");
    }

    @AfterEach
    void tearDown() {
        TraceContext.clear();
    }

    @Test
    void okShouldCarryFourContractFields() throws Exception {
        ApiResponse<String> response = ApiResponse.ok("payload");

        assertThat(response.getCode()).isZero();
        assertThat(response.getMessage()).isEqualTo("OK");
        assertThat(response.getData()).isEqualTo("payload");
        assertThat(response.getTraceId()).isEqualTo("abc123def4567890");

        String json = objectMapper.writeValueAsString(response);
        assertThat(json).contains("\"code\":0", "\"message\":\"OK\"", "\"data\":\"payload\"",
                "\"traceId\":\"abc123def4567890\"");
        assertThat(json).doesNotContain("errors");
    }

    @Test
    void failShouldReturnNullDataAndErrorCode() {
        ApiResponse<Void> response = ApiResponse.fail(ErrorCode.RESOURCE_NOT_FOUND);

        assertThat(response.getCode()).isEqualTo(3001);
        assertThat(response.getData()).isNull();
        assertThat(response.getErrors()).isNull();
        assertThat(response.getTraceId()).isEqualTo("abc123def4567890");
    }

    @Test
    void failShouldSerializeErrorsOnlyWhenPresent() throws Exception {
        ApiResponse<Void> response = ApiResponse.fail(ErrorCode.PARAM_INVALID, "参数校验失败",
                List.of(new FieldErrorItem("email", "格式非法", null)));

        String json = objectMapper.writeValueAsString(response);
        assertThat(json).contains("\"errors\":[", "\"field\":\"email\"", "\"reason\":\"格式非法\"");
        assertThat(json).doesNotContain("rejectedValue");
    }
}
