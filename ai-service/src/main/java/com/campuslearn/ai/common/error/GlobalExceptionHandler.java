package com.campuslearn.ai.common.error;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.common.trace.TraceContext;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 全局异常渲染（契约 {@code Implements.md} §1.2/§1.3/§14）。
 *
 * <p>参数类错误统一 {@code 400 + 1001}；业务异常按其 {@link ErrorCode} 映射 HTTP 状态；
 * 未知异常 {@code 500 + 7001} 且只记日志、不向前端泄露堆栈/SQL/密钥。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBizException(BizException ex) {
        ErrorCode errorCode = ex.errorCode();
        log.warn("business exception code={} message={} traceId={}",
                errorCode.code(), ex.getMessage(), TraceContext.currentTraceId());
        ApiResponse<Void> body = new ApiResponse<>(
                errorCode.code(), ex.getMessage(), null, TraceContext.currentTraceId());
        return ResponseEntity.status(errorCode.httpStatus()).body(body);
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            BindException.class,
            HandlerMethodValidationException.class,
            ConstraintViolationException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class})
    public ResponseEntity<ApiResponse<Void>> handleParamException(Exception ex) {
        log.warn("parameter validation failed: {} traceId={}",
                ex.getClass().getSimpleName(), TraceContext.currentTraceId());
        return paramInvalid();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnknownException(Exception ex) {
        log.error("unexpected internal error traceId={}", TraceContext.currentTraceId(), ex);
        ErrorCode errorCode = ErrorCode.INTERNAL_ERROR;
        ApiResponse<Void> body = new ApiResponse<>(
                errorCode.code(), errorCode.defaultMessage(), null, TraceContext.currentTraceId());
        return ResponseEntity.status(errorCode.httpStatus()).body(body);
    }

    private ResponseEntity<ApiResponse<Void>> paramInvalid() {
        ErrorCode errorCode = ErrorCode.PARAM_INVALID;
        ApiResponse<Void> body = new ApiResponse<>(
                errorCode.code(), errorCode.defaultMessage(), null, TraceContext.currentTraceId());
        return ResponseEntity.status(errorCode.httpStatus()).body(body);
    }
}
