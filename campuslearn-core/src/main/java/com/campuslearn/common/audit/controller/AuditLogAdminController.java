package com.campuslearn.common.audit.controller;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.audit.service.AuditQueryService;
import com.campuslearn.common.audit.vo.AuditLogVO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 审计日志查询接口（Implements.md §10.3）：仅 ADMIN，只读。
 */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
public class AuditLogAdminController {

    private final AuditQueryService auditQueryService;

    public AuditLogAdminController(AuditQueryService auditQueryService) {
        this.auditQueryService = auditQueryService;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ApiResponse<PageResult<AuditLogVO>> list(
            @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResponse.ok(auditQueryService.list(actorId, action, targetType,
                parseTime(from), parseTime(to), page, pageSize));
    }

    private OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (Exception e) {
            throw new com.campuslearn.common.exception.BizException(
                    com.campuslearn.common.error.ErrorCode.PARAM_INVALID, "时间格式非法：" + value);
        }
    }
}
