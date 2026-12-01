package com.campuslearn.common.error;

import lombok.Getter;

/**
 * 错误码唯一事实源，逐行对齐 {@code Implements.md} §14「错误码总表」。
 *
 * <p>红线：错误码只加不删、不复用已废弃 code；新增必须同步契约文档与测试。
 * HTTP 状态映射由本枚举承载，Controller/Service 不得自行拼 HTTP 状态码。
 */
@Getter
public enum ErrorCode {

    OK(0, 200, "OK"),

    PARAM_INVALID(1001, 400, "参数校验失败"),
    PAGINATION_INVALID(1002, 400, "分页参数非法"),
    INTERNAL_ERROR(7001, 500, "服务内部异常，请稍后重试"),

    UNAUTHORIZED(2001, 401, "未登录或登录已失效"),
    FORBIDDEN(2002, 403, "无权限执行该操作"),
    USER_FROZEN(2003, 403, "账号已被冻结"),

    RESOURCE_NOT_FOUND(3001, 404, "资源不存在"),
    COURSE_NOT_ON_SHELF(3002, 404, "课程不存在或未上架"),
    LEARNING_NOT_ENTITLED(3003, 403, "未购买/未开通学习"),

    DUPLICATE_REQUEST(4001, 409, "重复提交"),
    ORDER_STATE_ILLEGAL(4002, 409, "当前状态不允许该操作"),
    IDEMPOTENCY_CONFLICT(4003, 409, "幂等键冲突"),
    BUSINESS_RULE_VIOLATION(5001, 422, "业务校验失败"),

    RATE_LIMITED(6001, 429, "请求过于频繁，请稍后再试"),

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
}
