package com.campuslearn.order.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.campuslearn.common.enums.OrderStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 订单实体（表 {@code orders}）。活性唯一索引见 V3 迁移（RED-04 已批准）：
 * {@code active_flag} 生成列 + {@code uk_orders_user_course_active}。
 */
@Getter
@Setter
@TableName(value = "orders", autoResultMap = true)
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private Long userId;

    private Long courseId;

    /** 下单时冻结：title/priceCent。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> courseSnapshot;

    private Integer amountCent;

    private String remark;

    private OrderStatus status;

    private LocalDateTime expireAt;

    private LocalDateTime paidAt;

    private LocalDateTime cancelledAt;

    private String cancelReason;

    private Integer version;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}

