package com.campuslearn.common.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.common.audit.entity.AuditLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 审计日志数据访问（只增；无 update/delete 暴露）。
 */
@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {
}
