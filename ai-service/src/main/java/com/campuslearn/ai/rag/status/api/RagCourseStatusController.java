package com.campuslearn.ai.rag.status.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.rag.status.RagCourseStatusService;
import com.campuslearn.ai.rag.status.api.dto.RagCourseStatusRequest;
import com.campuslearn.ai.rag.status.api.dto.RagCourseStatusResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部课程上下架同步接口（{@code Implements.md} v1.4 §11.7.2）：
 * {@code POST /internal/v1/rag/course-status}。
 *
 * <p>业务侧在课程状态变更事务<b>提交后</b>调用（§4.5/§10.4）；成功 200 + {@code data}，
 * traceId 与请求体一致（§11 通用约定）。
 */
@RestController
@RequestMapping("/internal/v1/rag")
public class RagCourseStatusController {

    private final RagCourseStatusService ragCourseStatusService;

    public RagCourseStatusController(RagCourseStatusService ragCourseStatusService) {
        this.ragCourseStatusService = ragCourseStatusService;
    }

    @PostMapping("/course-status")
    public ApiResponse<RagCourseStatusResponse> sync(@Valid @RequestBody RagCourseStatusRequest request) {
        return ApiResponse.ok(ragCourseStatusService.sync(request), request.traceId());
    }
}
