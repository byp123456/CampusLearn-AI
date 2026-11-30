package com.campuslearn.common.api;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.trace.TraceContext;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;

import java.util.List;

/**
 * 统一响应体，字段严格对齐 {@code Implements.md} §1.2 / §1.3。
 *
 * <p>成功：{@code code=0, message="OK", data=业务数据, traceId=链路ID}；
 * 失败：{@code data=null}，参数校验类错误额外携带 {@code errors[]}。
 *
 * @param <T> 业务数据类型
 */
@Getter
public final class ApiResponse<T> {

    /** 0 表示成功；非 0 为业务错误码。 */
    private final int code;
    /** 可直接展示的用户可读信息，禁止包含堆栈/SQL/密钥。 */
    private final String message;
    /** 成功为业务数据，失败为 null。 */
    private final T data;
    /** 全链路追踪 ID。 */
    private final String traceId;
    /** 仅参数校验类错误返回；其他错误为 null 且不参与序列化。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final List<FieldErrorItem> errors;

    private ApiResponse(int code, String message, T data, String traceId, List<FieldErrorItem> errors) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.traceId = traceId;
        this.errors = errors;
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.OK.getCode(), ErrorCode.OK.getDefaultMessage(),
                data, TraceContext.currentTraceId(), null);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(ErrorCode.OK.getCode(), ErrorCode.OK.getDefaultMessage(),
                null, TraceContext.currentTraceId(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.getDefaultMessage(), null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return fail(errorCode, message, null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message, List<FieldErrorItem> errors) {
        return new ApiResponse<>(errorCode.getCode(), message, null, TraceContext.currentTraceId(), errors);
    }
}
