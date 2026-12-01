package com.campuslearn.common.exception;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.trace.TraceIdFilter;
import com.campuslearn.smoke.ProbeBindRequest;
import com.campuslearn.smoke.ProbeController;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new TraceIdFilter())
                .build();
    }

    @Test
    void validationErrorShouldReturn1001WithFieldErrors() throws Exception {
        mockMvc.perform(post("/test/probe/validate")
                        .contentType("application/json")
                        .content("{\"name\":\"\",\"email\":\"ab@\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")))
                .andExpect(jsonPath("$.errors[?(@.field=='password')].rejectedValue").doesNotExist())
                .andExpect(jsonPath("$.errors[?(@.field=='email')].rejectedValue").doesNotExist());
    }

    @Test
    void bizExceptionShouldMapToContractHttpStatus() throws Exception {
        mockMvc.perform(get("/test/probe/biz"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.message").value("资源不存在"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void unknownExceptionShouldReturn7001WithoutLeakingDetails() throws Exception {
        mockMvc.perform(get("/test/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(7001))
                .andExpect(jsonPath("$.message").value("服务内部异常，请稍后重试"))
                .andExpect(content().string(not(containsString("db password leaked"))))
                .andExpect(content().string(not(containsString("java."))));
    }

    @Test
    void rateLimitShouldReturn429WithRateLimitHeaders() throws Exception {
        mockMvc.perform(get("/test/probe/limit"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(6001))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Retry-After", "30"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("X-RateLimit-Limit", "5"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("X-RateLimit-Remaining", "0"));
    }

    @Test
    void accessDeniedShouldMapTo403And2002() throws Exception {
        mockMvc.perform(get("/test/probe/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void duplicateKeyShouldMapTo409And4001() throws Exception {
        mockMvc.perform(get("/test/probe/duplicate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4001));
    }

    @Test
    void uploadTooLargeShouldMapTo400And1001() throws Exception {
        mockMvc.perform(get("/test/probe/too-large"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void constraintViolationShouldKeepFieldPathAndMaskSensitiveValue() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        ProbeBindRequest request = new ProbeBindRequest();
        request.setPassword("abc");
        ConstraintViolationException exception =
                new ConstraintViolationException(validator.validate(request));

        ResponseEntity<ApiResponse<Void>> response =
                new GlobalExceptionHandler().handleConstraintViolation(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(1001);
        assertThat(response.getBody().getErrors())
                .hasSize(2)
                .filteredOn(item -> "password".equals(item.field()))
                .singleElement()
                .satisfies(item -> assertThat(item.rejectedValue()).isNull());
    }
}



