package com.campuslearn.contract;

import com.campuslearn.common.ratelimit.RateLimitService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P0 接口契约测试矩阵（T1.21）：成功/参数错误/权限错误三类抽样，断言统一错误码。
 *
 * <p>测试 profile 放行全部请求（TestSecurityConfig），权限拒绝由方法级 {@code @PreAuthorize}
 * 触发并应映射为 403/2002（G4 F-01 回归）；Redis 限流以 Mock 隔离，避免测试依赖外部中间件。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContractApiTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RateLimitService rateLimitService;

    @Test
    void registerWithInvalidBodyShouldReturn1001WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"email\":\"bad\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors[0].field").exists());
    }

    @Test
    void loginWithWrongAccountShouldReturn2001() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"no_such_user_xyz\",\"password\":\"Passw0rdA\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void courseListWithOversizedPageShouldReturn1002() throws Exception {
        mockMvc.perform(get("/api/v1/courses").param("page", "1").param("pageSize", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void unknownCourseShouldReturn3001() throws Exception {
        mockMvc.perform(get("/api/v1/courses/99999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    void createOrderWithoutIdempotencyKeyShouldReturn1001() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void paymentCallbackWithBadSignatureShouldReturn2001() throws Exception {
        mockMvc.perform(post("/api/v1/orders/payment/callback")
                        .header("X-Sign", "bad-sign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"ORD1\",\"paymentNo\":\"PAY1\",\"amountCent\":100,\"status\":\"SUCCESS\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void uploadWithoutLoginShouldReturn2001() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png",
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47});
        mockMvc.perform(multipart("/api/v1/files").file(file).param("bizType", "AVATAR"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void anonymousAdminRoleChangeShouldReturn403And2002() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/users/999/role")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"TEACHER\",\"confirm\":true}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void anonymousAuditLogQueryShouldReturn403And2002() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit-logs"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void tracelessErrorResponseShouldContainTraceId() throws Exception {
        mockMvc.perform(get("/api/v1/courses").param("pageSize", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}

