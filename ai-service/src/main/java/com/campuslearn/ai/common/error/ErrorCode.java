package com.campuslearn.ai.common.error;

/**
 * ai-service 错误码子集，逐行对齐 {@code Implements.md} §14「错误码总表」。
 *
 * <p>红线：错误码只加不删、不复用已废弃 code；HTTP 状态映射由本枚举承载，
 * Controller/Filter 不得自行拼 HTTP 状态码。
 */
public enum ErrorCode {

    OK(0, 200, "OK"),

    PARAM_INVALID(1001, 400, "参数校验失败"),
    PAGINATION_INVALID(1002, 400, "分页参数非法"),
    INTERNAL_ERROR(7001, 500, "服务内部异常，请稍后重试"),

    RESOURCE_NOT_FOUND(3001, 404, "资源不存在"),
    BUSINESS_CONFLICT(5001, 422, "业务校验失败，请重试"),

    INTERNAL_SIGN_INVALID(2010, 401, "内部调用签名校验失败"),
    INTERNAL_NONCE_REPLAY(2011, 401, "内部调用重复"),
    INTERNAL_CALLER_FORBIDDEN(2012, 403, "内部调用方未授权"),

    AI_UNAVAILABLE(7002, 503, "AI 服务暂不可用"),
    AI_DEPENDENCY_TIMEOUT(7003, 503, "依赖服务超时");

    private final int code;
    private final int httpStatus;
    private final String defaultMessage;

    ErrorCode(int code, int httpStatus, String defaultMessage) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public int code() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
