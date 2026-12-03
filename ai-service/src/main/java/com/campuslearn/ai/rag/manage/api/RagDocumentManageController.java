package com.campuslearn.ai.rag.manage.api;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.rag.manage.RagDocumentManageService;
import com.campuslearn.ai.rag.manage.api.dto.RagDocumentDeleteResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部 RAG 文档删除接口（{@code Implements.md} v1.4 §11.7.1）：
 * {@code DELETE /internal/v1/rag/documents/{documentId}}。
 *
 * <p>{@code /internal/v1/**} 由 {@link com.campuslearn.ai.internal.sign.InternalSignatureFilter}
 * 强制内部签名（§2）；DELETE 无请求体，签名按空 body 的 sha256（§2.1）；traceId 取 {@code X-Trace-Id}。
 */
@RestController
@RequestMapping("/internal/v1/rag")
public class RagDocumentManageController {

    private final RagDocumentManageService ragDocumentManageService;

    public RagDocumentManageController(RagDocumentManageService ragDocumentManageService) {
        this.ragDocumentManageService = ragDocumentManageService;
    }

    @DeleteMapping("/documents/{documentId}")
    public ApiResponse<RagDocumentDeleteResponse> delete(@PathVariable("documentId") long documentId) {
        return ApiResponse.ok(ragDocumentManageService.delete(documentId));
    }
}
