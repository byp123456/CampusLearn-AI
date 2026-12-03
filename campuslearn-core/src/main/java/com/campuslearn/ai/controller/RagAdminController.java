package com.campuslearn.ai.controller;

import com.campuslearn.ai.dto.RagIngestRequest;
import com.campuslearn.ai.dto.RagSearchRequest;
import com.campuslearn.ai.service.RagAdminService;
import com.campuslearn.ai.vo.RagDocumentDeleteVO;
import com.campuslearn.ai.vo.RagDocumentVO;
import com.campuslearn.ai.vo.RagIngestTaskVO;
import com.campuslearn.ai.vo.RagIngestVO;
import com.campuslearn.ai.vo.RagSearchResponseVO;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RAG 管理公网接口（M2 T2.11，{@code Implements.md} v1.4 §8.1–§8.5）：
 * 业务鉴权/归属/校验后转发 ai-service 内部签名接口。
 *
 * <p>权限（§15）：入库/任务状态/文档列表/删除 = TEACHER（仅本人课程）/OPERATOR/ADMIN；
 * 检索调试 = OPERATOR/ADMIN。Controller 只做校验注解与路由，业务逻辑在 Service。
 */
@RestController
@RequestMapping("/api/v1/admin/rag")
public class RagAdminController {

    private final RagAdminService ragAdminService;

    public RagAdminController(RagAdminService ragAdminService) {
        this.ragAdminService = ragAdminService;
    }

    /**
     * 文档入库（异步）：业务先落 {@code course_documents}，再事务外转发内部入库；对外 202。
     */
    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @PostMapping("/ingest")
    public ResponseEntity<ApiResponse<RagIngestVO>> ingest(@Valid @RequestBody RagIngestRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(ragAdminService.ingest(request)));
    }

    /** 入库任务状态（失败码由 ai-service 脱敏后返回）。 */
    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/ingest/{taskId}")
    public ApiResponse<RagIngestTaskVO> taskStatus(@PathVariable("taskId") String taskId) {
        return ApiResponse.ok(ragAdminService.taskStatus(taskId));
    }

    /** 业务课程文档分页列表（教师仅本人课程；soft-deleted 不返回）。 */
    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @GetMapping("/documents")
    public ApiResponse<PageResult<RagDocumentVO>> documents(
            @RequestParam(name = "courseId", required = false) Long courseId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "pageSize", defaultValue = "10") int pageSize) {
        return ApiResponse.ok(ragAdminService.listDocuments(courseId, status, page, pageSize));
    }

    /** 删除文档：业务软删 + 提交后内部软删/删向量（幂等；检索 T+1min SLO）。 */
    @PreAuthorize("hasAnyRole('TEACHER','OPERATOR','ADMIN')")
    @DeleteMapping("/documents/{documentId}")
    public ApiResponse<RagDocumentDeleteVO> deleteDocument(@PathVariable("documentId") long documentId) {
        return ApiResponse.ok(ragAdminService.deleteDocument(documentId));
    }

    /** 检索调试（仅 OPERATOR/ADMIN；topK/efSearch 语义同内部 §11.6）。 */
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    @PostMapping("/search")
    public ApiResponse<RagSearchResponseVO> search(@Valid @RequestBody RagSearchRequest request) {
        return ApiResponse.ok(ragAdminService.search(request));
    }
}
