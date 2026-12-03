package com.campuslearn.ai.common.error;

/**
 * 业务异常（对齐 AGENTS.md §5.3）：业务语义必须用本异常传递，禁止裸 {@link RuntimeException}。
 *
 * <p>错误码逐行取 {@link ErrorCode}（{@code Implements.md} §14），HTTP 状态由错误码映射，
 * 统一由 {@link GlobalExceptionHandler} 渲染为 §1.3 错误体。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        super(errorCode.defaultMessage());
        this.errorCode = errorCode;
    }

    /**
     * @param message 可直接展示的补充信息（禁止堆栈/SQL/密钥）
     */
    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
