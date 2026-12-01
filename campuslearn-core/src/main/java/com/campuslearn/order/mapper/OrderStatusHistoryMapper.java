package com.campuslearn.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.order.entity.OrderStatusHistory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 订单状态历史数据访问。
 */
@Mapper
public interface OrderStatusHistoryMapper extends BaseMapper<OrderStatusHistory> {
}
