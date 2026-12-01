package com.campuslearn.common.exception;

import com.campuslearn.common.api.ApiResponse;
import com.campuslearn.common.api.FieldErrorItem;
import com.campuslearn.common.error.ErrorCode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import com.campuslearn.common.ratelimit.RateLimitExceededException;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.common.util.LogMasker;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 全局异常处理：把异常统一翻译为 {@link ApiResponse}，并严格映射 HTTP 状态。
 *
 * <p>三组规则：
 * <ol>
 *   <li>契约 §14 已定义错误码的异常 → 按错误码映射（BizException / 参数校验 / 资源不存在）。</li>
 *   <li>契约未定义错误码的 Spring MVC 4xx（405/415/406）→ {@code 1001 + HTTP 400}，
 *       理由见 {@code docs/decisions.md} D-M0-07；绝不允许落到 500/7001。</li>
 *   <li>未知异常 → {@code 7001} 固定文案，不泄露堆栈/SQL/内部类名。</li>
 * </ol>
 *
 * <p>安全约束：参数错误的敏感字段不返回 {@code rejectedValue}。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Set<String> SENSITIVE_FIELD_TOKENS = Set.of(
            "password", "passwd", "phone", "mobile", "email", "idcard", "id_card", "token", "secret");
    private static final int REJECTED_VALUE_MAX_LENGTH = 100;

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        return build(ErrorCode.PARAM_INVALID, fieldErrorItems(ex));
    }

    /**
     * {@code @ModelAttribute} 绑定校验失败（表单/query 绑定）。
     */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBindException(BindException ex) {
        log.warn("bind validation failed, traceId={}", TraceContext.currentTraceId());
        return build(ErrorCode.PARAM_INVALID, fieldErrorItems(ex));
    }

    private List<FieldErrorItem> fieldErrorItems(BindException ex) {
        List<FieldErrorItem> items = new ArrayList<>();
        for (ObjectError error : ex.getBindingResult().getAllErrors()) {
            if (error instanceof FieldError fieldError) {
                items.add(toFieldErrorItem(fieldError));
            } else {
                items.add(new FieldErrorItem(error.getObjectName(), safeMessage(error.getDefaultMessage()), null));
            }
        }
        if (!items.isEmpty()) {
            log.warn("param validation failed, traceId={}, fields={}",
                    TraceContext.currentTraceId(), items.stream().map(FieldErrorItem::field).toList());
        }
        return items;
    }

    /**
     * Spring 6.1 控制器方法级校验（{@code @RequestParam}/{@code @PathVariable} 上的约束）。
     * 必须在 {@code Exception} 兜底之前显式处理，否则会被误判为 500/7001。
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        List<FieldErrorItem> items = new ArrayList<>();
        ex.getAllValidationResults().forEach(result -> {
            String parameterName = result.getMethodParameter().getParameterName();
            String field = parameterName == null ? "parameter" : parameterName;
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                items.add(new FieldErrorItem(field, safeMessage(error.getDefaultMessage()), null));
            }
        });
        log.warn("handler method validation failed, traceId={}, fields={}",
                TraceContext.currentTraceId(), items.stream().map(FieldErrorItem::field).toList());
        return build(ErrorCode.PARAM_INVALID, items);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        List<FieldErrorItem> items = ex.getConstraintViolations().stream()
                .map(violation -> {
                    String propertyPath = violation.getPropertyPath().toString();
                    String field = stripMethodPrefix(propertyPath);
                    return new FieldErrorItem(
                            field,
                            safeMessage(violation.getMessage()),
                            isSensitive(field) ? null : maskRejectedValue(violation.getInvalidValue()));
                })
                .toList();
        log.warn("constraint violation, traceId={}, fields={}",
                TraceContext.currentTraceId(), items.stream().map(FieldErrorItem::field).toList());
        return build(ErrorCode.PARAM_INVALID, items);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.warn("unreadable request body, traceId={}", TraceContext.currentTraceId());
        return build(ErrorCode.PARAM_INVALID, "请求体格式非法");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException ex) {
        return build(ErrorCode.PARAM_INVALID, List.of(
                new FieldErrorItem(ex.getParameterName(), "缺少必填参数", null)));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingHeader(MissingRequestHeaderException ex) {
        return build(ErrorCode.PARAM_INVALID, List.of(
                new FieldErrorItem(ex.getHeaderName(), "缺少必填请求头", null)));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return build(ErrorCode.PARAM_INVALID, List.of(
                new FieldErrorItem(ex.getName(), "参数类型非法", null)));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingPart(MissingServletRequestPartException ex) {
        return build(ErrorCode.PARAM_INVALID, List.of(
                new FieldErrorItem(ex.getRequestPartName(), "缺少必填上传字段", null)));
    }

    /**
     * 业务代码主动抛出的 {@link ResponseStatusException}：保留原始 HTTP 状态，映射到统一错误码，
     * 不得被 {@code Exception} 兜底成 500/7001。
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleResponseStatus(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();
        ErrorCode errorCode = mapHttpStatus(status);
        log.info("response status exception, traceId={}, status={}", TraceContext.currentTraceId(), status);
        return ResponseEntity.status(status).body(ApiResponse.fail(errorCode, errorCode.getDefaultMessage()));
    }

    /**
     * Accept 头不支持时无法保证 JSON 可写（再次协商会二次失败），返回空 406 体；
     * 其余 4xx 都返回统一 JSON 体。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Void> handleNotAcceptable(HttpMediaTypeNotAcceptableException ex) {
        log.warn("not acceptable, traceId={}, accept={}", TraceContext.currentTraceId(),
                String.join(",", ex.getSupportedMediaTypes().stream().map(Object::toString).toList()));
        return ResponseEntity.status(406).build();
    }

    private ErrorCode mapHttpStatus(int status) {
        return switch (status) {
            case 401 -> ErrorCode.UNAUTHORIZED;
            case 403 -> ErrorCode.FORBIDDEN;
            case 404 -> ErrorCode.RESOURCE_NOT_FOUND;
            case 429 -> ErrorCode.RATE_LIMITED;
            case 422 -> ErrorCode.BUSINESS_RULE_VIOLATION;
            default -> status >= 500 ? ErrorCode.INTERNAL_ERROR : ErrorCode.PARAM_INVALID;
        };
    }

    /**
     * 契约未定义错误码的协议级 4xx，统一收敛为 1001/400（D-M0-07），避免兜底成 500/7001。
     */
    @ExceptionHandler({HttpRequestMethodNotSupportedException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<ApiResponse<Void>> handleProtocolClientError(Exception ex) {
        log.warn("protocol client error, traceId={}, type={}", TraceContext.currentTraceId(),
                ex.getClass().getSimpleName());
        return build(ErrorCode.PARAM_INVALID, "请求方式或内容类型不受支持");
    }

    /**
     * 限流：429/6001 + Retry-After/X-RateLimit-* 响应头（Implements.md §1.7）。
     */
    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleRateLimit(RateLimitExceededException ex) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("Retry-After", String.valueOf(ex.getRetryAfterSeconds()));
        headers.add("X-RateLimit-Limit", String.valueOf(ex.getLimit()));
        headers.add("X-RateLimit-Remaining", String.valueOf(ex.getRemaining()));
        headers.add("X-RateLimit-Reset", String.valueOf(ex.getResetEpochSeconds()));
        log.warn("rate limited, traceId={}, limit={}", TraceContext.currentTraceId(), ex.getLimit());
        return ResponseEntity.status(ErrorCode.RATE_LIMITED.getHttpStatus())
                .headers(headers)
                .body(ApiResponse.fail(ErrorCode.RATE_LIMITED));
    }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBizException(BizException ex) {
        log.info("biz exception, traceId={}, code={}, message={}",
                TraceContext.currentTraceId(), ex.getErrorCode().getCode(), ex.getMessage());
        return build(ex.getErrorCode(), ex.getMessage());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNotFound(Exception ex) {
        return build(ErrorCode.RESOURCE_NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND.getDefaultMessage());
    }

    /**
     * 方法级权限拒绝（@PreAuthorize）→ 403/2002，禁止落入 500/7001。
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("access denied, traceId={}", TraceContext.currentTraceId());
        return ResponseEntity.status(ErrorCode.FORBIDDEN.getHttpStatus())
                .body(ApiResponse.fail(ErrorCode.FORBIDDEN));
    }

    /**
     * 上传超过 multipart 限制 → 400/1001（与契约 §14 的 1001↔400 对齐；N-03）。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        log.warn("upload too large, traceId={}", TraceContext.currentTraceId());
        return ResponseEntity.status(ErrorCode.PARAM_INVALID.getHttpStatus())
                .body(ApiResponse.fail(ErrorCode.PARAM_INVALID, "上传文件超过大小限制"));
    }

    /**
     * 唯一索引冲突兜底 → 409/4001（并发注册/重名等竞态）。
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiResponse<Void>> handleDuplicateKey(DuplicateKeyException ex) {
        log.warn("duplicate key, traceId={}", TraceContext.currentTraceId());
        return ResponseEntity.status(ErrorCode.DUPLICATE_REQUEST.getHttpStatus())
                .body(ApiResponse.fail(ErrorCode.DUPLICATE_REQUEST, "数据已存在（重复提交）"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnhandled(Exception ex) {
        log.error("unhandled exception, traceId={}", TraceContext.currentTraceId(), ex);
        return build(ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getDefaultMessage());
    }

    private ResponseEntity<ApiResponse<Void>> build(ErrorCode errorCode, List<FieldErrorItem> errors) {
        return build(errorCode, errorCode.getDefaultMessage(), errors);
    }

    private ResponseEntity<ApiResponse<Void>> build(ErrorCode errorCode, String message) {
        return build(errorCode, message, null);
    }

    private ResponseEntity<ApiResponse<Void>> build(ErrorCode errorCode, String message, List<FieldErrorItem> errors) {
        return ResponseEntity.status(errorCode.getHttpStatus())
                .body(ApiResponse.fail(errorCode, message, errors));
    }

    private FieldErrorItem toFieldErrorItem(FieldError fieldError) {
        String rejectedValue = isSensitive(fieldError.getField())
                ? null
                : maskRejectedValue(fieldError.getRejectedValue());
        return new FieldErrorItem(fieldError.getField(), safeMessage(fieldError.getDefaultMessage()), rejectedValue);
    }

    private String maskRejectedValue(Object value) {
        if (value == null) {
            return null;
        }
        String masked = LogMasker.mask(String.valueOf(value));
        return masked.length() > REJECTED_VALUE_MAX_LENGTH
                ? masked.substring(0, REJECTED_VALUE_MAX_LENGTH)
                : masked;
    }

    private boolean isSensitive(String fieldPath) {
        String normalized = fieldPath.toLowerCase(Locale.ROOT);
        return SENSITIVE_FIELD_TOKENS.stream().anyMatch(normalized::contains);
    }

    private String safeMessage(String message) {
        return message == null || message.isBlank() ? "参数非法" : message;
    }

    /**
     * 去掉方法名校验路径前缀（如 {@code pageCourse.pageSize} → {@code pageSize}），保留嵌套字段路径。
     */
    private String stripMethodPrefix(String propertyPath) {
        int firstDot = propertyPath.indexOf('.');
        return firstDot >= 0 ? propertyPath.substring(firstDot + 1) : propertyPath;
    }
}



