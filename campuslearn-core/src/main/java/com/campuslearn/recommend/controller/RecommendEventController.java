package com.campuslearn.recommend.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.recommend.dto.RecommendEventsRequest;
import com.campuslearn.recommend.service.RecommendEventService;
import com.campuslearn.recommend.vo.RecommendEventAckVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 推荐埋点上报公网接口（M3 T3.5，{@code Implements.md} v1.5 §7.2 / REC-04 / D-M3-05）：
 * {@code POST /api/v1/recommendations/events}。
 *
 * <p>职责（AGENTS §3.1）：只做 Bean Validation 与路由，业务全部在 {@link RecommendEventService}；
 * 鉴权由安全链统一处理（登录用户，匿名 401/2001）。单批 ≤100、eventId 幂等、写失败只日志。
 */
@RestController
@RequestMapping("/api/v1/recommendations")
public class RecommendEventController {

    private final RecommendEventService recommendEventService;

    public RecommendEventController(RecommendEventService recommendEventService) {
        this.recommendEventService = recommendEventService;
    }

    @PostMapping("/events")
    public ApiResponse<RecommendEventAckVO> events(@Valid @RequestBody RecommendEventsRequest request) {
        return ApiResponse.ok(recommendEventService.record(request));
    }
}
