package com.campuslearn.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.order.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 订单数据访问。行锁查询用于支付回调/状态流转的并发安全。
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Select("SELECT * FROM orders WHERE order_no = #{orderNo} FOR UPDATE")
    Order selectByOrderNoForUpdate(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM orders WHERE id = #{id} FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM orders WHERE status = 'PENDING_PAYMENT' AND expire_at < NOW() "
            + "ORDER BY expire_at LIMIT #{limit}")
    List<Order> selectExpiredPending(@Param("limit") int limit);
}
