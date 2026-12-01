import {
  ApiError,
  DEFAULT_ERROR_MESSAGE,
  ErrorCodes,
  isApiError,
  messageForCode
} from '@/api/errors'

/**
 * 学习链路的错误语义映射（M1.7，`Implements.md` §14/§19）。
 *
 * 页面只需要按 `action` 决定引导：
 * - `PURCHASE`：3003 未购买/未开通 → 去课程详情/下单页；
 * - `RETRY`：6001 限流 / 网络异常 → 稍后重试；
 * - `LOGIN`：2001 未登录 → 去登录页；
 * - `BACK`：2002 越权 / 3001 不存在 → 返回上一级。
 */

export type LearningErrorKind =
  | 'ENTITLEMENT'
  | 'RATE_LIMIT'
  | 'FORBIDDEN'
  | 'UNAUTHORIZED'
  | 'NOT_FOUND'
  | 'PARAM_INVALID'
  | 'NETWORK'
  | 'OTHER'

export type LearningErrorAction = 'PURCHASE' | 'RETRY' | 'LOGIN' | 'BACK' | 'NONE'

export interface LearningErrorInfo {
  code: number
  kind: LearningErrorKind
  /** 可直接展示的文案（不泄露内部细节） */
  message: string
  action: LearningErrorAction
  traceId?: string
}

function fromApiError(error: ApiError): LearningErrorInfo {
  const base = { code: error.code, traceId: error.traceId }
  switch (error.code) {
    case ErrorCodes.LEARNING_NOT_ENTITLED:
      return {
        ...base,
        kind: 'ENTITLEMENT',
        message: messageForCode(ErrorCodes.LEARNING_NOT_ENTITLED),
        action: 'PURCHASE'
      }
    case ErrorCodes.RATE_LIMITED: {
      const retryAfter = error.retryAfter
      const message =
        typeof retryAfter === 'number' && retryAfter > 0
          ? `操作过于频繁，请在 ${Math.ceil(retryAfter)} 秒后重试`
          : '操作过于频繁，请稍后再试'
      return { ...base, kind: 'RATE_LIMIT', message, action: 'RETRY' }
    }
    case ErrorCodes.FORBIDDEN:
      return { ...base, kind: 'FORBIDDEN', message: '无权查看该课程的学习数据', action: 'BACK' }
    case ErrorCodes.UNAUTHORIZED:
      return {
        ...base,
        kind: 'UNAUTHORIZED',
        message: messageForCode(ErrorCodes.UNAUTHORIZED),
        action: 'LOGIN'
      }
    case ErrorCodes.RESOURCE_NOT_FOUND:
      return { ...base, kind: 'NOT_FOUND', message: '课程或章节不存在', action: 'BACK' }
    case ErrorCodes.PARAM_INVALID:
    case ErrorCodes.PAGINATION_INVALID:
      return { ...base, kind: 'PARAM_INVALID', message: messageForCode(error.code), action: 'NONE' }
    default:
      if (error.isNetworkError) {
        return {
          ...base,
          kind: 'NETWORK',
          message: messageForCode(error.code),
          action: 'RETRY'
        }
      }
      return { ...base, kind: 'OTHER', message: error.message || DEFAULT_ERROR_MESSAGE, action: 'NONE' }
  }
}

/** 任意异常 → 学习链路可展示的错误信息。 */
export function describeLearningError(error: unknown): LearningErrorInfo {
  if (isApiError(error)) {
    return fromApiError(error)
  }
  if (error instanceof Error && error.message.trim()) {
    return { code: 0, kind: 'OTHER', message: error.message, action: 'NONE' }
  }
  return { code: 0, kind: 'OTHER', message: DEFAULT_ERROR_MESSAGE, action: 'NONE' }
}
