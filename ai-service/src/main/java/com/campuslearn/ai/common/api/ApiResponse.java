package com.campuslearn.ai.common.api;

import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.common.trace.TraceContext;

/**
 * 统一响应体（对齐 {@code Implements.md} §1.2）：{@code code/message/data/traceId}。
 *
 * <p>内部接口成功响应同样使用本包裹（§11 通用约定，v1.4）；签名/nonce/caller 失败
 * 使用同一结构且不返回具体失败原因细节（§2.3）。
 *
 * @param <T> 业务数据类型
 */
public record ApiResponse<T>(int code, String message, T data, String traceId) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.OK.code(), ErrorCode.OK.defaultMessage(), data, traceIdOrPending());
    }

    public static <T> ApiResponse<T> ok(T data, String traceId) {
        return new ApiResponse<>(ErrorCode.OK.code(), ErrorCode.OK.defaultMessage(), data, traceId);
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String traceId) {
        return new ApiResponse<>(errorCode.code(), errorCode.defaultMessage(), null, traceId);
    }

    private static String traceIdOrPending() {
        String current = TraceContext.currentTraceId();
        return current != null ? current : "pending";
    }
}
