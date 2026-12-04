package com.campuslearn.recommend.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.recommend.dto.RecommendQuery;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.service.RecommendService;
import com.campuslearn.recommend.vo.RecommendResponseVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 推荐列表公网接口（M3 T3.4，{@code Implements.md} v1.5 §7.1 / REC-01~03）：
 * {@code GET /api/v1/recommendations}。
 *
 * <p>职责（AGENTS §3.1）：只做参数校验与路由，业务全部在 {@link RecommendService}；
 * 鉴权由安全链统一处理（登录用户，匿名 401/2001）。
 *
 * <p>参数：{@code scene}（HOME/COURSE_DETAIL/LEARNING，必填）、{@code courseId}（详情场景必填）、
 * {@code limit}（默认 5；&gt;10 由 Service 收敛，&lt;1 → 1001）。
 */
@RestController
@RequestMapping("/api/v1/recommendations")
public class RecommendController {

    private final RecommendService recommendService;

    public RecommendController(RecommendService recommendService) {
        this.recommendService = recommendService;
    }

    @GetMapping
    public ApiResponse<RecommendResponseVO> recommendations(
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) Long courseId,
            @RequestParam(defaultValue = "5") int limit) {
        RecommendQuery query = new RecommendQuery(RecommendScene.parse(scene), courseId, limit);
        return ApiResponse.ok(recommendService.recommend(query));
    }
}
