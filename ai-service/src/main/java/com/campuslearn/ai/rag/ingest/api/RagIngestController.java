package com.campuslearn.ai.rag.ingest.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.rag.ingest.RagIngestService;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestAcceptedResponse;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestRequest;
import com.campuslearn.ai.rag.ingest.api.dto.RagIngestTaskStatusResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部 RAG 入库接口（{@code Implements.md} v1.4 §11.4/§11.5）。
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；成功响应统一 §1.2 包裹；异步登记仍返回 HTTP 200 + {@code data.status=PROCESSING}。
 */
@RestController
@RequestMapping("/internal/v1/rag")
public class RagIngestController {

    private final RagIngestService ragIngestService;

    public RagIngestController(RagIngestService ragIngestService) {
        this.ragIngestService = ragIngestService;
    }

    /**
     * 文档入库（异步）{@code POST /internal/v1/rag/ingest}。
     *
     * <p>响应 traceId 取请求体 {@code traceId}（契约 §11 通用约定：与请求一致）。
     */
    @PostMapping("/ingest")
    public ApiResponse<RagIngestAcceptedResponse> ingest(@Valid @RequestBody RagIngestRequest request) {
        RagIngestAcceptedResponse response = ragIngestService.ingest(request);
        return ApiResponse.ok(response, request.traceId());
    }

    /**
     * 入库任务状态 {@code GET /internal/v1/rag/ingest/{taskId}}（GET 无 body，traceId 取 X-Trace-Id）。
     */
    @GetMapping("/ingest/{taskId}")
    public ApiResponse<RagIngestTaskStatusResponse> getTask(@PathVariable("taskId") String taskId) {
        return ApiResponse.ok(ragIngestService.getTaskStatus(taskId));
    }
}
