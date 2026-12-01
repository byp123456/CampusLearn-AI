package com.campuslearn.order.converter;

import com.campuslearn.order.entity.Order;
import com.campuslearn.order.entity.OrderStatusHistory;
import com.campuslearn.order.entity.Payment;
import com.campuslearn.order.vo.OrderDetailVO;
import com.campuslearn.order.vo.OrderSummaryVO;
import com.campuslearn.order.vo.OrderTimelineVO;
import com.campuslearn.order.vo.PaymentVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * 订单域 Entity → VO 转换（MapStruct）。
 */
@Mapper(componentModel = "spring")
public interface OrderConverter {

    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "orderNo", source = "order.orderNo")
    @Mapping(target = "courseId", source = "order.courseId")
    @Mapping(target = "courseSnapshot", source = "order.courseSnapshot")
    @Mapping(target = "amountCent", expression = "java(order.getAmountCent() == null ? 0 : order.getAmountCent())")
    @Mapping(target = "status", expression = "java(order.getStatus() == null ? null : order.getStatus().name())")
    @Mapping(target = "expireAt", expression = "java(toOffsetDateTime(order.getExpireAt()))")
    @Mapping(target = "paidAt", expression = "java(toOffsetDateTime(order.getPaidAt()))")
    @Mapping(target = "cancelledAt", expression = "java(toOffsetDateTime(order.getCancelledAt()))")
    @Mapping(target = "cancelReason", source = "order.cancelReason")
    @Mapping(target = "remark", source = "order.remark")
    @Mapping(target = "createdAt", expression = "java(toOffsetDateTime(order.getCreatedAt()))")
    @Mapping(target = "payment", source = "payment")
    @Mapping(target = "timeline", source = "timeline")
    OrderDetailVO toDetail(Order order, Payment payment, List<OrderTimelineVO> timeline);

    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "orderNo", source = "order.orderNo")
    @Mapping(target = "userId", expression = "java(order.getUserId() == null ? 0L : order.getUserId())")
    @Mapping(target = "courseId", source = "order.courseId")
    @Mapping(target = "courseTitle", expression = "java(courseTitle(order.getCourseSnapshot()))")
    @Mapping(target = "amountCent", expression = "java(order.getAmountCent() == null ? 0 : order.getAmountCent())")
    @Mapping(target = "status", expression = "java(order.getStatus() == null ? null : order.getStatus().name())")
    @Mapping(target = "createdAt", expression = "java(toOffsetDateTime(order.getCreatedAt()))")
    OrderSummaryVO toSummary(Order order);

    @Mapping(target = "paymentNo", source = "paymentNo")
    @Mapping(target = "amountCent", expression = "java(payment.getAmountCent() == null ? 0 : payment.getAmountCent())")
    @Mapping(target = "status", expression = "java(payment.getStatus() == null ? null : payment.getStatus().name())")
    @Mapping(target = "paidAt", expression = "java(toOffsetDateTime(payment.getPaidAt()))")
    PaymentVO toPaymentVO(Payment payment);

    @Mapping(target = "fromStatus", expression = "java(history.getFromStatus() == null ? null : history.getFromStatus().name())")
    @Mapping(target = "toStatus", expression = "java(history.getToStatus() == null ? null : history.getToStatus().name())")
    @Mapping(target = "reason", source = "reason")
    @Mapping(target = "operatorId", source = "operatorId")
    @Mapping(target = "createdAt", expression = "java(toOffsetDateTime(history.getCreatedAt()))")
    OrderTimelineVO toTimelineVO(OrderStatusHistory history);

    default String courseTitle(Map<String, Object> snapshot) {
        if (snapshot == null) {
            return null;
        }
        Object title = snapshot.get("title");
        return title == null ? null : String.valueOf(title);
    }

    default OffsetDateTime toOffsetDateTime(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
    }
}


