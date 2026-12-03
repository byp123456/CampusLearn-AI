package com.campuslearn.ai.chat.api;

import com.campuslearn.ai.chat.ChatService;
import com.campuslearn.ai.chat.api.dto.ChatAnswerResponse;
import com.campuslearn.ai.chat.api.dto.ChatRequest;
import com.campuslearn.ai.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部答疑接口（{@code Implements.md} v1.4 §11.1）：{@code POST /internal/v1/chat}。
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；响应为 §6.1 data 结构 + §1.2 包裹，traceId 与请求体一致。
 * 低置信/模型异常均返回 HTTP 200 + 兜底结构（不抛 5xx）。
 */
@RestController
@RequestMapping("/internal/v1")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/chat")
    public ApiResponse<ChatAnswerResponse> chat(@Valid @RequestBody ChatRequest request) {
        return ApiResponse.ok(chatService.chat(request), request.traceId());
    }
}
