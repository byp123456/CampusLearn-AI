package com.campuslearn.ai.exception;

import com.campuslearn.common.error.ErrorCode;
import lombok.Getter;

/**
 * 调用 ai-service 失败（HTTP 非 2xx，或响应不符合契约）。
 *
 * <p>契约见 {@code Implements.md} §2/§11/§14：本异常<b>携带 ai-service 内部 code 与 HTTP status</b>，
 * 供调用方（T2.9 答疑编排）记录日志、判断是否可重试，但**不得直接透传给前端**——
 * 对外统一经 {@link #toPublicErrorCode()} / {@link #getPublicMessage()} 映射为契约已定义的
 * {@code 7002 AI_UNAVAILABLE} / {@code 7003 AI_DEPENDENCY_TIMEOUT}，避免泄露内部错误码与细节。
 *
 * <p>{@link #getMessage()} 固定为通用文案；内部 message 保存在 {@link #getInternalMessage()}，仅用于日志。
 */
@Getter
public class AiServiceException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** ai-service 返回的内部错误码（§14）；响应体无法解析时为 {@code 7001}。 */
    private final int internalCode;
    /** ai-service 返回的 HTTP 状态码；成功状态下的业务错误（防御分支）为 200。 */
    private final int httpStatus;
    /** 链路追踪 ID：优先取 ai-service 响应 body 中的 traceId，缺失时回退为本次请求 traceId。 */
    private final String traceId;
    /** 内部 message（ai-service 返回），仅用于排查/日志，禁止返回前端。 */
    private final String internalMessage;

    public AiServiceException(int internalCode, int httpStatus, String traceId, String internalMessage) {
        this(internalCode, httpStatus, traceId, internalMessage, null);
    }

    public AiServiceException(int internalCode, int httpStatus, String traceId,
                              String internalMessage, Throwable cause) {
        super("AI 服务调用失败", cause);
        this.internalCode = internalCode;
        this.httpStatus = httpStatus;
        this.traceId = traceId;
        this.internalMessage = internalMessage;
    }

    /**
     * 是否内部签名类失败（2010/2011/2012）——通常是密钥/时钟/caller 配置问题，需要运维告警而非重试。
     */
    public boolean signingFailure() {
        return internalCode == ErrorCode.INTERNAL_SIGN_INVALID.getCode()
                || internalCode == ErrorCode.INTERNAL_NONCE_REPLAY.getCode()
                || internalCode == ErrorCode.INTERNAL_CALLER_FORBIDDEN.getCode();
    }

    /**
     * 可对前端暴露的错误码（§14 既有 AI 错误码）：7003 依赖超时，其余统一 7002 AI 不可用。
     */
    public ErrorCode toPublicErrorCode() {
        if (internalCode == ErrorCode.AI_DEPENDENCY_TIMEOUT.getCode()
                || httpStatus == 504
                || httpStatus == 408) {
            return ErrorCode.AI_DEPENDENCY_TIMEOUT;
        }
        return ErrorCode.AI_UNAVAILABLE;
    }

    /** 可对前端暴露的通用文案（不含 ai-service 内部细节）。 */
    public String getPublicMessage() {
        return toPublicErrorCode().getDefaultMessage();
    }
}
