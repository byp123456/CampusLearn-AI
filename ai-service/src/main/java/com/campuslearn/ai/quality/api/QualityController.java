package com.campuslearn.ai.quality.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.quality.QualityQueryService;
import com.campuslearn.ai.quality.api.dto.LowConfidenceQueryPageResponse;
import com.campuslearn.ai.quality.api.dto.QualityMetricsResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部质量台接口（M3 T3.7，{@code Implements.md} v1.5.1 §11.9）：
 *
 * <ul>
 *   <li>{@code GET /internal/v1/quality/low-confidence}：低置信 query 分页列表（§11.9.1，P1 接口 M3 实现）；</li>
 *   <li>{@code GET /internal/v1/quality/metrics}：降级/熔断指标（§11.9.2，P1 接口 M3 实现，P0 诚实口径）。</li>
 * </ul>
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；GET 无 body，响应 {@code traceId} 取 {@code X-Trace-Id} 头（TraceIdFilter 归一化后
 * 与响应头一致）。参数非法 → {@code 1001}，分页非法/深翻页 → {@code 1002}。
 */
@RestController
@RequestMapping("/internal/v1/quality")
public class QualityController {

    private final QualityQueryService qualityQueryService;

    public QualityController(QualityQueryService qualityQueryService) {
        this.qualityQueryService = qualityQueryService;
    }

    /** 低置信 query 列表（page 默认 1、pageSize 1–100 默认 10；from/to/courseId/fallbackType 可选）。 */
    @GetMapping("/low-confidence")
    public ApiResponse<LowConfidenceQueryPageResponse> lowConfidence(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "pageSize", required = false) Integer pageSize,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "courseId", required = false) Long courseId,
            @RequestParam(name = "fallbackType", required = false) String fallbackType) {
        return ApiResponse.ok(qualityQueryService.listLowConfidence(
                page, pageSize, from, to, courseId, fallbackType));
    }

    /** 降级/熔断指标（from/to 必填 ISO-8601；granularity=hour/day 默认 day）。 */
    @GetMapping("/metrics")
    public ApiResponse<QualityMetricsResponse> metrics(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "granularity", required = false) String granularity) {
        return ApiResponse.ok(qualityQueryService.metrics(from, to, granularity));
    }
}
