package com.campuslearn.ai.recommend.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.recommend.RecommendRerankService;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankRequest;
import com.campuslearn.ai.recommend.api.dto.RecommendRerankResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部推荐重排接口（{@code Implements.md} v1.5 §11.2）：{@code POST /internal/v1/recommend/rerank}。
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；成功响应为 §1.2 包裹，traceId 与请求体一致。
 *
 * <p>降级契约（REC-03）：模型失败/超时/熔断/非法 JSON 均返回 HTTP 200 + 兜底结构
 * （原候选顺序 + 无解释），<b>不抛 5xx</b>，业务侧不因 AI 失败而失败。
 */
@RestController
@RequestMapping("/internal/v1/recommend")
public class RecommendRerankController {

    private final RecommendRerankService rerankService;

    public RecommendRerankController(RecommendRerankService rerankService) {
        this.rerankService = rerankService;
    }

    @PostMapping("/rerank")
    public ApiResponse<RecommendRerankResponse> rerank(@Valid @RequestBody RecommendRerankRequest request) {
        return ApiResponse.ok(rerankService.rerank(request), request.traceId());
    }
}
