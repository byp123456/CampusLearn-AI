package com.campuslearn.common.exception;

import com.campuslearn.common.error.ErrorCode;
import lombok.Getter;

/**
 * 业务异常。业务语义只用本异常传递，禁止用 {@link RuntimeException} 承载业务含义。
 *
 * <p>{@code code} 必须来自 {@link ErrorCode}，由全局异常处理器统一映射 HTTP 状态与响应体。
 */
@Getter
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        super(errorCode.getDefaultMessage());
        this.errorCode = errorCode;
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
