package com.campuslearn.ai.faq.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.faq.FaqManagementService;
import com.campuslearn.ai.faq.api.dto.FaqCreateRequest;
import com.campuslearn.ai.faq.api.dto.FaqCreatedResponse;
import com.campuslearn.ai.faq.api.dto.FaqDeletedResponse;
import com.campuslearn.ai.faq.api.dto.FaqListResponse;
import com.campuslearn.ai.faq.api.dto.FaqUpdateRequest;
import com.campuslearn.ai.faq.api.dto.FaqUpdatedResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部 FAQ 接口（{@code Implements.md} v1.4 §11.8）：兜底查询 + 运营维护。
 *
 * <ul>
 *   <li>{@code GET /internal/v1/faq}：低置信兜底查询（不传 page）/ 运营分页查询（传 page）；</li>
 *   <li>{@code POST /internal/v1/faq}：新增（公网转发自 §9.3）；</li>
 *   <li>{@code PUT /internal/v1/faq/{faqId}}：全量更新；</li>
 *   <li>{@code DELETE /internal/v1/faq/{faqId}}：物理删除。</li>
 * </ul>
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；POST/PUT 的 traceId 取请求体，GET/DELETE 取 {@code X-Trace-Id} 头。
 */
@RestController
@RequestMapping("/internal/v1/faq")
public class FaqController {

    private final FaqManagementService faqManagementService;

    public FaqController(FaqManagementService faqManagementService) {
        this.faqManagementService = faqManagementService;
    }

    @GetMapping
    public ApiResponse<FaqListResponse> list(
            @RequestParam(name = "courseId", required = false) Long courseId,
            @RequestParam(name = "enabled", required = false) Boolean enabled,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "pageSize", required = false) Integer pageSize,
            @RequestParam(name = "limit", required = false) Integer limit) {
        return ApiResponse.ok(faqManagementService.list(courseId, enabled, page, pageSize, limit));
    }

    @PostMapping
    public ApiResponse<FaqCreatedResponse> create(@Valid @RequestBody FaqCreateRequest request) {
        return ApiResponse.ok(faqManagementService.create(request), request.traceId());
    }

    @PutMapping("/{faqId}")
    public ApiResponse<FaqUpdatedResponse> update(@PathVariable("faqId") long faqId,
                                                  @Valid @RequestBody FaqUpdateRequest request) {
        return ApiResponse.ok(faqManagementService.update(faqId, request), request.traceId());
    }

    @DeleteMapping("/{faqId}")
    public ApiResponse<FaqDeletedResponse> delete(@PathVariable("faqId") long faqId) {
        return ApiResponse.ok(faqManagementService.delete(faqId));
    }
}
