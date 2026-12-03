package com.campuslearn.ai.internal.sign;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.support.InternalSignTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 内部签名过滤器集成测试（MockMvc + 真实 Redis database=1）。
 *
 * <p>覆盖契约 {@code Implements.md} §2.3：正确签名通过、错签 2010、时间窗 2010、
 * nonce 重放 2011、caller 未授权 2012、缺头 2010；双密钥轮换；请求体缓存可被 controller 二次读取。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InternalSignatureFilterTest.EchoTestConfiguration.class)
class InternalSignatureFilterTest {

    private static final String TRACE_ID = "trace-sign-filter-01";
    private static final String PATH_HEALTH = "/internal/v1/health";
    private static final String PATH_ECHO = "/internal/v1/test/echo";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("正确签名 → 200（health 需签名，选择不放行匿名）")
    void validSignature_passes() throws Exception {
        mockMvc.perform(signedGet(PATH_HEALTH, null, System.currentTimeMillis(), newNonce(),
                        signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(InternalSignTestSupport.HEADER_TRACE, TRACE_ID))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.data.status").value("UP"));
    }

    @Test
    @DisplayName("签名串 query 按字典序排序：乱序 query 仍通过")
    void validSignature_sortsQueryKeys() throws Exception {
        // 用 URI 上的 query 保证 MockHttpServletRequest#getQueryString() 非空（.param() 不写 queryString）
        MockHttpServletRequestBuilder request = get(PATH_HEALTH + "?b=2&a=1");
        InternalSignTestSupport.signed(request, "GET", PATH_HEALTH, "a=1&b=2", new byte[0],
                signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                System.currentTimeMillis(), newNonce(), TRACE_ID);
        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("错签 → 401 + 2010（错误体为统一 ApiResponse，含 traceId）")
    void wrongSignature_returns2010() throws Exception {
        long ts = System.currentTimeMillis();
        MockHttpServletRequestBuilder request = get(PATH_HEALTH);
        InternalSignTestSupport.signed(request, "GET", PATH_HEALTH, null, new byte[0],
                "wrong-secret", InternalSignTestSupport.DEFAULT_CALLER, ts, newNonce(), TRACE_ID);
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(InternalSignTestSupport.HEADER_TRACE, TRACE_ID))
                .andExpect(jsonPath("$.code").value(2010))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("缺失签名相关请求头 → 401 + 2010")
    void missingHeaders_returns2010() throws Exception {
        mockMvc.perform(get(PATH_HEALTH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("时间戳超出 ±300s 时间窗 → 401 + 2010")
    void expiredTimestamp_returns2010() throws Exception {
        long expired = System.currentTimeMillis() - 301_000L;
        mockMvc.perform(signedGet(PATH_HEALTH, null, expired, newNonce(),
                        signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    @Test
    @DisplayName("时间戳非法（非数字）→ 401 + 2010")
    void malformedTimestamp_returns2010() throws Exception {
        long ts = System.currentTimeMillis();
        String sign = InternalSignTestSupport.sign("GET", PATH_HEALTH, null, new byte[0], ts,
                "nonce-abc", signProperties.getSecret());
        mockMvc.perform(get(PATH_HEALTH)
                        .header(InternalSignTestSupport.HEADER_SIGN, sign)
                        .header(InternalSignTestSupport.HEADER_TIMESTAMP, "not-a-number")
                        .header(InternalSignTestSupport.HEADER_NONCE, "nonce-abc")
                        .header(InternalSignTestSupport.HEADER_CALLER, InternalSignTestSupport.DEFAULT_CALLER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2010));
    }

    @Test
    @DisplayName("caller 非 business-monolith → 403 + 2012")
    void wrongCaller_returns2012() throws Exception {
        mockMvc.perform(signedGet(PATH_HEALTH, null, System.currentTimeMillis(), newNonce(),
                        signProperties.getSecret(), "other-service"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2012));
    }

    @Test
    @DisplayName("nonce 5 分钟内重放 → 第一次 200，第二次 401 + 2011")
    void nonceReplay_returns2011() throws Exception {
        long ts = System.currentTimeMillis();
        String nonce = newNonce();
        MockHttpServletRequestBuilder first = get(PATH_HEALTH);
        InternalSignTestSupport.signed(first, "GET", PATH_HEALTH, null, new byte[0],
                signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER, ts, nonce, TRACE_ID);
        mockMvc.perform(first).andExpect(status().isOk());

        MockHttpServletRequestBuilder replay = get(PATH_HEALTH);
        InternalSignTestSupport.signed(replay, "GET", PATH_HEALTH, null, new byte[0],
                signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER, ts, nonce, TRACE_ID);
        mockMvc.perform(replay)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2011));
    }

    @Test
    @DisplayName("双密钥轮换：secret-next 签名同样通过")
    void secretNextRotation_passes() throws Exception {
        assertNotNull(signProperties.getSecretNext(), "test profile 应配置 secret-next 以覆盖轮换场景");
        mockMvc.perform(signedGet(PATH_HEALTH, null, System.currentTimeMillis(), newNonce(),
                        signProperties.getSecretNext(), InternalSignTestSupport.DEFAULT_CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("POST 请求体按原始 UTF-8 字节签名，controller 仍可读取缓存 body")
    void postBody_isCachedAndReadableByController() throws Exception {
        String body = "{\"question\":\"你好，Spring AI\",\"courseId\":20001}";
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        long ts = System.currentTimeMillis();
        MockHttpServletRequestBuilder request = post(PATH_ECHO)
                .contentType(MediaType.APPLICATION_JSON)
                .content(bodyBytes);
        InternalSignTestSupport.signed(request, "POST", PATH_ECHO, null, bodyBytes,
                signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER, ts, newNonce(), TRACE_ID);

        String echoJson = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        Map<?, ?> response = objectMapper.readValue(echoJson, Map.class);
        Map<?, ?> data = (Map<?, ?>) response.get("data");
        assertEquals(body, data.get("body"));
        assertEquals(body.getBytes(StandardCharsets.UTF_8).length, data.get("bytes"));
    }

    @Test
    @DisplayName("过滤器仅作用于 /internal/v1/**；/actuator/health 无需内部签名")
    void nonInternalPath_notFiltered() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("失败响应 traceId 透传入站 X-Trace-Id")
    void failureResponse_echoesIncomingTraceId() throws Exception {
        long ts = System.currentTimeMillis();
        MockHttpServletRequestBuilder request = get(PATH_HEALTH);
        InternalSignTestSupport.signed(request, "GET", PATH_HEALTH, null, new byte[0],
                "wrong-secret", InternalSignTestSupport.DEFAULT_CALLER, ts, newNonce(), "trace-echo-check-01");
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(InternalSignTestSupport.HEADER_TRACE, "trace-echo-check-01"))
                .andExpect(jsonPath("$.traceId").value("trace-echo-check-01"));
    }

    private MockHttpServletRequestBuilder signedGet(String path, String rawQuery, long timestamp, String nonce,
                                                    String secret, String caller) {
        MockHttpServletRequestBuilder request = get(path);
        return InternalSignTestSupport.signed(request, "GET", path, rawQuery, new byte[0],
                secret, caller, timestamp, nonce, TRACE_ID);
    }

    private String newNonce() {
        return InternalSignTestSupport.newNonce();
    }

    /** 测试专用 echo 端点：验证请求体缓存（生产内部端点后续由 T2.3+ 提供）。 */
    @TestConfiguration
    static class EchoTestConfiguration {
        @Bean
        EchoController echoController() {
            return new EchoController();
        }
    }

    @RestController
    static class EchoController {
        @PostMapping("/internal/v1/test/echo")
        ApiResponse<Map<String, Object>> echo(@RequestBody(required = false) String body) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("body", body);
            data.put("length", body == null ? 0 : body.length());
            data.put("bytes", body == null ? 0 : body.getBytes(StandardCharsets.UTF_8).length);
            return ApiResponse.ok(data);
        }
    }
}
