package com.campuslearn.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M4 T4.4 安全响应头回归（{@code docs/spec/M4-hardening.md} §5.2）。
 *
 * <p>真实安全链（关闭 test profile 的 permitAll 链）验证最小安全头：
 * {@code X-Content-Type-Options: nosniff}、{@code X-Frame-Options: DENY}、
 * {@code Referrer-Policy: no-referrer}、{@code Permissions-Policy} 最小集；
 * 同时断言<b>未启用 CSP</b>（避免破坏前端 SPA，登记为 P1 残余风险）。
 *
 * <p>覆盖成功响应（公开课程列表）、失败响应（404 课程不存在）与安全链错误响应（匿名 401），
 * 确保安全头不因错误路径丢失。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false"
})
class M4SecurityHeadersTest {

    private static final String NOSNIFF = "nosniff";
    private static final String FRAME_DENY = "DENY";
    private static final String REFERRER_NO_REFERRER = "no-referrer";

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("公开接口 200：X-Content-Type-Options/X-Frame-Options/Referrer-Policy/Permissions-Policy 齐备")
    void publicEndpointShouldCarryMinimalSecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/courses"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", NOSNIFF))
                .andExpect(header().string("X-Frame-Options", FRAME_DENY))
                .andExpect(header().string("Referrer-Policy", REFERRER_NO_REFERRER))
                .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
                .andExpect(header().string("Permissions-Policy", containsString("microphone=()")))
                .andExpect(header().string("Permissions-Policy", containsString("geolocation=()")))
                .andExpect(header().string("Permissions-Policy", containsString("payment=()")))
                // 不启用 CSP：避免破坏前端 SPA（M4 Spec §5.2），残余风险见证据
                .andExpect(header().doesNotExist("Content-Security-Policy"));
    }

    @Test
    @DisplayName("业务错误响应（404/3001）同样携带安全头（HeaderWriterFilter 早于异常映射）")
    void businessErrorResponseShouldStillCarrySecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/courses/99999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001))
                .andExpect(header().string("X-Content-Type-Options", NOSNIFF))
                .andExpect(header().string("X-Frame-Options", FRAME_DENY))
                .andExpect(header().string("Referrer-Policy", REFERRER_NO_REFERRER));
    }

    @Test
    @DisplayName("安全链 401（匿名访问推荐）不丢安全头，且响应体仍为统一 401/2001")
    void securityChainErrorResponseShouldStillCarrySecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations").param("scene", "HOME"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001))
                .andExpect(header().string("X-Content-Type-Options", NOSNIFF))
                .andExpect(header().string("X-Frame-Options", FRAME_DENY))
                .andExpect(header().string("Referrer-Policy", REFERRER_NO_REFERRER))
                .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
                .andExpect(header().string("Permissions-Policy", not(containsString("camera=(self)"))));
    }
}
