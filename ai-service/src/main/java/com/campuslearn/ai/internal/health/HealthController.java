package com.campuslearn.ai.internal.health;

import com.campuslearn.ai.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部健康接口（契约 {@code Implements.md} §11.3）：{@code GET /internal/v1/health}。
 *
 * <p>强制内部签名（{@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}）；
 * 成功响应按 §11 通用约定使用 §1.2 包裹：{@code {code:0,message:"OK",data:{status,components},traceId}}。
 * GET 无 body，签名按空 body 的 sha256 计算（§2.1）。
 */
@RestController
@RequestMapping("/internal/v1")
public class HealthController {

    private final HealthService healthService;

    public HealthController(HealthService healthService) {
        this.healthService = healthService;
    }

    @GetMapping("/health")
    public ApiResponse<HealthResponse> health() {
        return ApiResponse.ok(healthService.check());
    }
}
