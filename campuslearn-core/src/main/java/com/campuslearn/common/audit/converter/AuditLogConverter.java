package com.campuslearn.common.audit.converter;

import com.campuslearn.common.audit.entity.AuditLog;
import com.campuslearn.common.audit.vo.AuditLogVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 审计日志 Entity → VO 转换（MapStruct）。
 */
@Mapper(componentModel = "spring")
public interface AuditLogConverter {

    @Mapping(target = "auditId", source = "id")
    @Mapping(target = "createdAt", expression = "java(toOffsetDateTime(log.getCreatedAt()))")
    AuditLogVO toVO(AuditLog log);

    default OffsetDateTime toOffsetDateTime(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
    }
}
