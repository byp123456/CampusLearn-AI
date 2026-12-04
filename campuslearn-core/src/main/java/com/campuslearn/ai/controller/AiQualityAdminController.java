package com.campuslearn.ai.controller;

import com.campuslearn.ai.service.AiQualityAdminService;
import com.campuslearn.ai.vo.LowConfidenceQueryVO;
import com.campuslearn.ai.vo.QualityMetricsVO;
import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 质量台公网接口（M3 T3.7/T3.8，{@code Implements.md} v1.5.1 §9.1/§9.2，仅 OPERATOR/ADMIN）：
 * 鉴权后转发 ai-service 内部质量数据接口（§11.9）；不新增「加入 FAQ」接口——前端用 M2
 * {@code POST /api/v1/admin/ai/faq}（§9.3）组合完成（预填 question + 人工 answer）。
 *
 * <p>参数非法 → 400/{@code 1001}（from/to、fallbackType、courseId）或 400/{@code 1002}
 * （分页/深翻页，§1.5）；内部不可用 → 503/{@code 7002}/{@code 7003}（不泄露内部细节）。
 */
@RestController
@RequestMapping("/api/v1/admin/ai/quality")
@PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
public class AiQualityAdminController {

    private final AiQualityAdminService aiQualityAdminService;

    public AiQualityAdminController(AiQualityAdminService aiQualityAdminService) {
        this.aiQualityAdminService = aiQualityAdminService;
    }

    /** 低置信 query 列表（分页/课程/时间/fallbackType 筛选；口径见 §11.9.1）。 */
    @GetMapping("/low-confidence")
    public ApiResponse<PageResult<LowConfidenceQueryVO>> lowConfidence(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "10") int pageSize,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "courseId", required = false) Long courseId,
            @RequestParam(name = "fallbackType", required = false) String fallbackType) {
        return ApiResponse.ok(aiQualityAdminService.listLowConfidence(
                from, to, courseId, fallbackType, page, pageSize));
    }

    /** 降级/熔断统计（含 note 口径说明；字段语义见 §9.2/§11.9.2）。 */
    @GetMapping("/metrics")
    public ApiResponse<QualityMetricsVO> metrics(
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "granularity", required = false) String granularity) {
        return ApiResponse.ok(aiQualityAdminService.metrics(from, to, granularity));
    }
}
