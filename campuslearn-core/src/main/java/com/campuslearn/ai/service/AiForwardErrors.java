package com.campuslearn.ai.service;

import com.campuslearn.ai.exception.AiServiceException;
import com.campuslearn.ai.exception.AiServiceUnavailableException;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

/**
 * ai-service 内部调用错误 → 公网错误的映射（M2 T2.11/T2.12 admin 转发）。
 *
 * <p>约束：内部错误码/堆栈/细节<b>不得</b>直接暴露给前端（§11 通用约定）。映射规则：
 * <ul>
 *   <li>资源不存在（内部 3001）→ 公网 404/3001；</li>
 *   <li>参数非法（1001/1002）→ 400/1001 或 400/1002；</li>
 *   <li>业务冲突（5001）→ 422/5001；</li>
 *   <li>依赖超时（7003）→ 503/7003；</li>
 *   <li>网络不可达/签名失败/其他 → 503/7002（不泄露内部细节，日志另行记录）。</li>
 * </ul>
 */
public final class AiForwardErrors {

    private AiForwardErrors() {
    }

    /**
     * 把 ai-service 客户端异常转换为对公网可暴露的 {@link BizException}。
     *
     * @throws RuntimeException 非 AI 客户端异常原样抛出（编程错误应暴露为 500 而非 AI 降级）
     */
    public static RuntimeException map(RuntimeException ex) {
        if (ex instanceof AiServiceUnavailableException unavailable) {
            return new BizException(unavailable.toPublicErrorCode());
        }
        if (ex instanceof AiServiceException aiException) {
            ErrorCode mapped = switch (aiException.getInternalCode()) {
                case 3001 -> ErrorCode.RESOURCE_NOT_FOUND;
                case 1001 -> ErrorCode.PARAM_INVALID;
                case 1002 -> ErrorCode.PAGINATION_INVALID;
                case 5001 -> ErrorCode.BUSINESS_RULE_VIOLATION;
                case 7003 -> ErrorCode.AI_DEPENDENCY_TIMEOUT;
                default -> ErrorCode.AI_UNAVAILABLE;
            };
            return new BizException(mapped);
        }
        throw ex;
    }
}
