package com.campuslearn.ai.controller;

import com.campuslearn.ai.dto.AiChatRequest;
import com.campuslearn.ai.service.AiChatService;
import com.campuslearn.ai.vo.AiChatResponseVO;
import com.campuslearn.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 课程答疑公网接口（M2 T2.9，{@code Implements.md} v1.4 §6.1）：{@code POST /api/v1/ai/chat}。
 *
 * <p>职责（AGENTS §3.1）：只做 Bean Validation 与路由，业务全部在 {@link AiChatService}；
 * 鉴权由安全链统一处理（登录用户；权限矩阵 §15 AI 答疑 = STUDENT/TEACHER/OPERATOR/ADMIN）。
 *
 * <p>降级契约：ai-service 不可达/超时/熔断时仍返回 HTTP 200 + {@code fallback=true}
 * {@code fallbackType=AI_BUSY}（附热门课程），不抛 5xx（AC-M2-08）；错误码 1001/3003/6001/7002
 * 由全局异常处理器统一映射。
 */
@RestController
@RequestMapping("/api/v1/ai")
public class AiChatController {

    private final AiChatService aiChatService;

    public AiChatController(AiChatService aiChatService) {
        this.aiChatService = aiChatService;
    }

    @PostMapping("/chat")
    public ApiResponse<AiChatResponseVO> chat(@Valid @RequestBody AiChatRequest request) {
        return ApiResponse.ok(aiChatService.chat(request));
    }
}
