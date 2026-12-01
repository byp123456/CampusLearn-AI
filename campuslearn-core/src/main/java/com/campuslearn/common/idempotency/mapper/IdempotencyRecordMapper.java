package com.campuslearn.common.idempotency.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.common.idempotency.entity.IdempotencyRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 幂等记录数据访问（Key 主键保证唯一）。
 */
@Mapper
public interface IdempotencyRecordMapper extends BaseMapper<IdempotencyRecord> {
}
