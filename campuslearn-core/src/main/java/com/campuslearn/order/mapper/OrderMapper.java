package com.campuslearn.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.order.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 订单数据访问。行锁查询用于支付回调/状态流转的并发安全。
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Select("SELECT * FROM orders WHERE order_no = #{orderNo} FOR UPDATE")
    Order selectByOrderNoForUpdate(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM orders WHERE id = #{id} FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);

    /**
     * 课程销售统计（MIN-05 口径，Implements.md §4.8）：
     * {@code paidOrderCount/paidAmountCent} 只统计**当前状态为 PAID** 的订单（不含退款单）；
     * {@code refundedOrderCount} 只统计**终态 REFUNDED** 的订单（REFUNDING 为事务内瞬态，不单列）。
     */
    @Select("SELECT COUNT(*) AS paidOrderCount, IFNULL(SUM(amount_cent), 0) AS paidAmountCent, "
            + "(SELECT COUNT(*) FROM orders r WHERE r.course_id = #{courseId} AND r.status = 'REFUNDED') AS refundedOrderCount "
            + "FROM orders WHERE course_id = #{courseId} AND status = 'PAID'")
    Map<String, Object> selectSalesStats(@Param("courseId") long courseId);

    @Select("SELECT * FROM orders WHERE status = 'PENDING_PAYMENT' AND expire_at < NOW() "
            + "ORDER BY expire_at LIMIT #{limit}")
    List<Order> selectExpiredPending(@Param("limit") int limit);
}

