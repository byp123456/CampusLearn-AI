package com.campuslearn.common.audit.vo;

import java.time.OffsetDateTime;

/**
 * 审计日志 VO（Implements.md §13/§10.3）：只读字段，不含敏感信息。
 */
public record AuditLogVO(
        long auditId,
        long actorId,
        String actorRole,
        String action,
        String targetType,
        String targetId,
        String result,
        String ip,
        String userAgent,
        String traceId,
        OffsetDateTime createdAt) {
}
