package com.campuslearn.common.idempotency.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 幂等记录（表 {@code idempotency_records}，D-M1-05）：
 * 同 Key 同请求体返回首次结果；同 Key 异体 4003；PROCESSING 视为并发冲突。
 */
@Getter
@Setter
@TableName("idempotency_records")
public class IdempotencyRecord {

    @TableId(type = IdType.INPUT)
    private String idempotencyKey;

    private Long userId;

    private String requestHash;

    private String responseBody;

    private Integer httpStatus;

    private String state;

    private LocalDateTime createdAt;

    private LocalDateTime expiresAt;
}
