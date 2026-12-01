package com.campuslearn.common.audit.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.audit.converter.AuditLogConverter;
import com.campuslearn.common.audit.entity.AuditLog;
import com.campuslearn.common.audit.mapper.AuditLogMapper;
import com.campuslearn.common.audit.vo.AuditLogVO;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * 审计日志查询（Implements.md §10.3，仅 ADMIN）：
 * 支持 actorId/action/targetType 与时间范围筛选，分页上限由 PageGuard 守门。
 */
@Service
public class AuditQueryService {

    private final AuditLogMapper auditLogMapper;
    private final AuditLogConverter auditLogConverter;

    public AuditQueryService(AuditLogMapper auditLogMapper, AuditLogConverter auditLogConverter) {
        this.auditLogMapper = auditLogMapper;
        this.auditLogConverter = auditLogConverter;
    }

    public PageResult<AuditLogVO> list(Long actorId, String action, String targetType,
                                       OffsetDateTime from, OffsetDateTime to,
                                       int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        LambdaQueryWrapper<AuditLog> wrapper = new LambdaQueryWrapper<>();
        if (actorId != null) {
            wrapper.eq(AuditLog::getActorId, actorId);
        }
        if (action != null && !action.isBlank()) {
            wrapper.eq(AuditLog::getAction, action.trim());
        }
        if (targetType != null && !targetType.isBlank()) {
            wrapper.eq(AuditLog::getTargetType, targetType.trim());
        }
        if (from != null) {
            wrapper.ge(AuditLog::getCreatedAt, from.toLocalDateTime());
        }
        if (to != null) {
            wrapper.le(AuditLog::getCreatedAt, to.toLocalDateTime());
        }
        wrapper.orderByDesc(AuditLog::getId);
        Page<AuditLog> result = auditLogMapper.selectPage(new Page<>(page, pageSize), wrapper);
        return PageResult.from(result, auditLogConverter::toVO);
    }
}
