package com.campuslearn.ai.exception;

import com.campuslearn.common.error.ErrorCode;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;

/**
 * ai-service 不可达 / 超时 / 本地签名密钥缺失导致的调用失败。
 *
 * <p>继承 {@link AiServiceException}，便于上层用<b>单一 catch</b> 覆盖全部 ai-service 故障并降级
 * （AC-M2-08：ai-service 关闭时业务侧返回 fallback，不抛 5xx）；需要区分网络类故障时也可单独捕获本类型。
 *
 * <p>{@code internalCode/httpStatus} 无服务端响应，固定为 0；{@link #isTimeout()} 标识是否超时类，
 * 供上层选择 {@code 7003} 或 {@code 7002} 兜底语义。
 */
public class AiServiceUnavailableException extends AiServiceException {

    private static final long serialVersionUID = 1L;

    /** 是否超时类失败（读超时/连接超时），用于对外 errorCode 选择 7003。 */
    private final boolean timeout;

    private AiServiceUnavailableException(String internalMessage, Throwable cause, boolean timeout) {
        super(0, 0, null, internalMessage, cause);
        this.timeout = timeout;
    }

    /** 网络异常（连接拒绝/DNS/IO 等）或超时。 */
    public static AiServiceUnavailableException networkFailure(String operation, Throwable cause) {
        return new AiServiceUnavailableException("网络异常：" + operation, cause, isTimeoutCause(cause));
    }

    /** 判断异常链里是否含超时类异常（供日志/上层区分 7003 与 7002 语义）。 */
    public static boolean isTimeoutCause(Throwable cause) {
        return isTimeout(cause);
    }

    /** 本地未配置 {@code app.ai.internal-sign.secret}：直接降级，不发出无签名请求。 */
    public static AiServiceUnavailableException signingNotConfigured(String operation) {
        return new AiServiceUnavailableException("内部签名密钥未配置：" + operation, null, false);
    }

    public boolean isTimeout() {
        return timeout;
    }

    @Override
    public ErrorCode toPublicErrorCode() {
        return timeout ? ErrorCode.AI_DEPENDENCY_TIMEOUT : ErrorCode.AI_UNAVAILABLE;
    }

    private static boolean isTimeout(Throwable cause) {
        for (Throwable current = cause; current != null; current = current.getCause()) {
            if (current instanceof HttpTimeoutException
                    || current instanceof SocketTimeoutException
                    || current instanceof TimeoutException) {
                return true;
            }
            if (current == current.getCause()) {
                break;
            }
        }
        return false;
    }
}
