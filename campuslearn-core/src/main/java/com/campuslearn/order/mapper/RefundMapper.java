package com.campuslearn.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.order.entity.Refund;
import org.apache.ibatis.annotations.Mapper;

/**
 * 退款单数据访问。
 */
@Mapper
public interface RefundMapper extends BaseMapper<Refund> {
}
