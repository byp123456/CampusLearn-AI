package com.campuslearn.smoke;

import com.campuslearn.common.trace.TraceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M0 冒烟：统一响应、traceId 透传、校验/业务/未知异常、协议级 4xx、未知路径与 /error 出口，
 * 端到端走真实 Spring 上下文。
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ApiSmokeTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void successResponseShouldMatchContractEnvelope() throws Exception {
        MvcResult result = mockMvc.perform(get("/test/probe/ok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.data.pong").value(true))
                .andExpect(jsonPath("$.traceId", matchesPattern("^[0-9a-f]{16}$")))
                .andReturn();

        String responseTraceId = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.traceId");
        assertThat(result.getResponse().getHeader(TraceContext.HEADER)).isEqualTo(responseTraceId);
    }

    @Test
    void incomingTraceIdShouldBeReusedInHeaderAndBody() throws Exception {
        mockMvc.perform(get("/test/probe/ok").header(TraceContext.HEADER, "abcdef1234567890"))
                .andExpect(status().isOk())
                .andExpect(header().string(TraceContext.HEADER, "abcdef1234567890"))
                .andExpect(jsonPath("$.traceId").value("abcdef1234567890"));
    }

    @Test
    void validationErrorShouldReturn1001WithErrors() throws Exception {
        mockMvc.perform(post("/test/probe/validate")
                        .contentType("application/json")
                        .content("{\"name\":\"\",\"email\":\"bad\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.message").value("参数校验失败"))
                .andExpect(jsonPath("$.errors", hasSize(3)))
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")))
                .andExpect(jsonPath("$.errors[?(@.field=='password')].rejectedValue").doesNotExist())
                .andExpect(jsonPath("$.errors[?(@.field=='email')].rejectedValue").doesNotExist())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void missingHeaderShouldReturn1001WithHeaderField() throws Exception {
        mockMvc.perform(get("/test/probe/header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.errors[*].field", hasItem("X-Probe")));
    }

    @Test
    void missingQueryParameterShouldReturn1001WithField() throws Exception {
        mockMvc.perform(get("/test/probe/query"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.errors[*].field", hasItem("q")));
    }

    @Test
    void bindValidationErrorShouldReturn1001WithFields() throws Exception {
        mockMvc.perform(get("/test/probe/bind"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[?(@.field=='password')].rejectedValue").doesNotExist());
    }

    @Test
    void responseStatusExceptionShouldPreserveHttpStatusAndMapCode() throws Exception {
        mockMvc.perform(get("/test/probe/status"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    void notAcceptableShouldReturn406WithoutFallingThroughTo500() throws Exception {
        mockMvc.perform(get("/test/probe/ok").accept(org.springframework.http.MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    void pathVariableConstraintShouldReturn1001() throws Exception {
        mockMvc.perform(get("/test/probe/path/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors", hasSize(1)));
    }

    @Test
    void unsupportedMethodShouldNotFallThroughTo500() throws Exception {
        mockMvc.perform(post("/test/probe/ok"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void unsupportedMediaTypeShouldNotFallThroughTo500() throws Exception {
        mockMvc.perform(post("/test/probe/validate")
                        .contentType("text/plain")
                        .content("not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void bizExceptionShouldReturn3001() throws Exception {
        mockMvc.perform(get("/test/probe/biz"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    void unhandledExceptionShouldReturn7001WithoutLeak() throws Exception {
        mockMvc.perform(get("/test/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(7001))
                .andExpect(jsonPath("$.message").value("服务内部异常，请稍后重试"))
                .andExpect(content().string(not(containsString("db password leaked"))))
                .andExpect(content().string(not(containsString("java."))));
    }

    @Test
    void unknownPathShouldReturnUnified3001() throws Exception {
        mockMvc.perform(get("/api/v1/not-exists"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void errorEndpointShouldReturnUnifiedBodyWithTraceId() throws Exception {
        mockMvc.perform(get("/error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(7001))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}


