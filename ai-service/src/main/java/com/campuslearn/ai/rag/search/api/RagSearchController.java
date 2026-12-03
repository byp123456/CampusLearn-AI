package com.campuslearn.ai.rag.search.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.rag.search.RagSearchService;
import com.campuslearn.ai.rag.search.api.dto.RagSearchRequest;
import com.campuslearn.ai.rag.search.api.dto.RagSearchResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部检索调试接口（{@code Implements.md} v1.4 §11.6）：{@code POST /internal/v1/rag/search}。
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；成功响应统一 §1.2 包裹，traceId 与请求体一致（§11 通用约定）。
 */
@RestController
@RequestMapping("/internal/v1/rag")
public class RagSearchController {

    private final RagSearchService ragSearchService;

    public RagSearchController(RagSearchService ragSearchService) {
        this.ragSearchService = ragSearchService;
    }

    @PostMapping("/search")
    public ApiResponse<RagSearchResponse> search(@Valid @RequestBody RagSearchRequest request) {
        return ApiResponse.ok(ragSearchService.search(request), request.traceId());
    }
}
