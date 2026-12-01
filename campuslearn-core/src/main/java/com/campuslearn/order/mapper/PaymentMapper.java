package com.campuslearn.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.order.entity.Payment;
import org.apache.ibatis.annotations.Mapper;

/**
 * 支付流水数据访问。
 */
@Mapper
public interface PaymentMapper extends BaseMapper<Payment> {
}
