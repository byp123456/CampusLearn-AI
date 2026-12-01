package com.campuslearn.order.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.common.enums.OrderStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 订单状态历史（表 {@code order_status_histories}）：每次流转留痕。
 */
@Getter
@Setter
@TableName("order_status_histories")
public class OrderStatusHistory {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private OrderStatus fromStatus;

    private OrderStatus toStatus;

    private Long operatorId;

    private String reason;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
