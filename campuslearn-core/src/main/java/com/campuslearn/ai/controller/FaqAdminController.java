package com.campuslearn.ai.controller;

import com.campuslearn.ai.dto.FaqCreateRequest;
import com.campuslearn.ai.dto.FaqUpdateRequest;
import com.campuslearn.ai.service.FaqAdminService;
import com.campuslearn.ai.vo.FaqCreatedVO;
import com.campuslearn.ai.vo.FaqDeletedVO;
import com.campuslearn.ai.vo.FaqUpdatedVO;
import com.campuslearn.ai.vo.FaqVO;
import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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
 * FAQ 运营公网接口（M2 T2.12，{@code Implements.md} v1.4 §9.3/§9.4，仅 OPERATOR/ADMIN）：
 * 鉴权后转发 ai-service 内部 FAQ 接口（§11.8），FAQ 数据存 ai-service PG，变更即时生效。
 */
@RestController
@RequestMapping("/api/v1/admin/ai/faq")
@PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
public class FaqAdminController {

    private final FaqAdminService faqAdminService;

    public FaqAdminController(FaqAdminService faqAdminService) {
        this.faqAdminService = faqAdminService;
    }

    /** 新增 FAQ：对外 201 + data.faqId（契约 §9.3）。 */
    @PostMapping
    public ResponseEntity<ApiResponse<FaqCreatedVO>> create(@Valid @RequestBody FaqCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(faqAdminService.create(request)));
    }

    /** FAQ 分页查询（courseId 可选过滤）。 */
    @GetMapping
    public ApiResponse<PageResult<FaqVO>> list(
            @RequestParam(name = "courseId", required = false) Long courseId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "10") int pageSize) {
        return ApiResponse.ok(faqAdminService.list(courseId, page, pageSize));
    }

    /** 更新 FAQ（全量覆盖；不存在 → 3001）。 */
    @PutMapping("/{faqId}")
    public ApiResponse<FaqUpdatedVO> update(@PathVariable("faqId") long faqId,
                                            @Valid @RequestBody FaqUpdateRequest request) {
        return ApiResponse.ok(faqAdminService.update(faqId, request));
    }

    /** 删除 FAQ（物理删除；不存在 → 3001）。 */
    @DeleteMapping("/{faqId}")
    public ApiResponse<FaqDeletedVO> delete(@PathVariable("faqId") long faqId) {
        return ApiResponse.ok(faqAdminService.delete(faqId));
    }
}
