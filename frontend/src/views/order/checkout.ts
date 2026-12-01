import { ErrorCodes, isApiError, toUserMessage } from '@/api/errors'

/**
 * 下单页纯逻辑（F6）：备注校验、前置校验、错误码 → 可操作文案。
 *
 * 页面只负责调用 API 与展示；文案/动作映射放在此处便于单测（AC-FE-06）。
 */

/** 备注长度上限（契约 §5.1 `remark` ≤200）。 */
export const CHECKOUT_REMARK_MAX = 200

/** 未识别异常（非 ApiError）使用的哨兵值，不对应任何契约错误码。 */
const UNKNOWN_CODE = 0

export type CheckoutRecovery =
  /** 可原地重试（幂等键复用；4003 会先重置 Key） */
  | 'retry'
  /** 引导去「我的订单」查看已有订单 */
  | 'view-orders'
  /** 登录态失效 → 重新登录 */
  | 'relogin'
  /** 课程状态变化 → 刷新课程详情 */
  | 'refresh'

export interface CheckoutErrorInfo {
  code: number
  /** 面向用户的主文案（含错误码，便于与后端日志对齐） */
  message: string
  /** 后端原始 message（与主文案不同时展示为次要信息） */
  detail?: string
  traceId: string
  /** 是否应重置幂等键（仅 4003：同 Key 不同请求体，复用会继续冲突） */
  resetKey: boolean
  recovery: CheckoutRecovery
}

interface CheckoutErrorPreset {
  message: string
  resetKey: boolean
  recovery: CheckoutRecovery
}

/**
 * 错误码 → 文案/动作（Implements.md §5.1）：
 * - 4001 未完成订单重复下单；
 * - 4003 幂等键冲突（同 Key 不同请求体）；
 * - 5001 已购买/业务校验失败；
 * - 3001/3002 课程不存在/未上架；2001/2002 认证与权限。
 */
const CHECKOUT_ERROR_PRESETS: Readonly<Record<number, CheckoutErrorPreset>> = {
  [ErrorCodes.DUPLICATE_REQUEST]: {
    message: '你已有一笔未完成的同课程订单（4001），请到「我的订单」继续支付或先取消。',
    resetKey: false,
    recovery: 'view-orders'
  },
  [ErrorCodes.IDEMPOTENCY_CONFLICT]: {
    message: '幂等键与本次请求内容不一致（4003），已自动重置幂等键，请重新提交。',
    resetKey: true,
    recovery: 'retry'
  },
  [ErrorCodes.BUSINESS_RULE_VIOLATION]: {
    message: '下单校验未通过（5001）：可能已购买该课程，或订单状态已变化。',
    resetKey: false,
    recovery: 'view-orders'
  },
  [ErrorCodes.COURSE_NOT_ON_SHELF]: {
    message: '课程已下架或未上架（3002），暂时无法下单。',
    resetKey: false,
    recovery: 'refresh'
  },
  [ErrorCodes.RESOURCE_NOT_FOUND]: {
    message: '课程不存在（3001），可能已被删除。',
    resetKey: false,
    recovery: 'refresh'
  },
  [ErrorCodes.FORBIDDEN]: {
    message: '当前账号无权下单（2002），请使用学生账号完成购买。',
    resetKey: false,
    recovery: 'retry'
  },
  [ErrorCodes.UNAUTHORIZED]: {
    message: '登录状态已失效（2001），请重新登录后再下单。',
    resetKey: false,
    recovery: 'relogin'
  }
}

/** 下单失败 → 可展示文案 + 恢复动作 + 是否重置幂等键。 */
export function describeCheckoutError(error: unknown): CheckoutErrorInfo {
  if (!isApiError(error)) {
    return {
      code: UNKNOWN_CODE,
      message: toUserMessage(error),
      traceId: '',
      resetKey: false,
      recovery: 'retry'
    }
  }

  const serverMessage = error.message?.trim()
  const preset = CHECKOUT_ERROR_PRESETS[error.code]
  const message = preset ? preset.message : serverMessage || toUserMessage(error)
  const detail = preset && serverMessage && serverMessage !== preset.message ? serverMessage : undefined

  return {
    code: error.code,
    message,
    detail,
    traceId: error.traceId ?? '',
    resetKey: preset?.resetKey ?? false,
    recovery: preset?.recovery ?? 'retry'
  }
}

/** 备注校验（仅长度，后端同样以 ≤200 校验）。 */
export function remarkIssue(value: string): string | null {
  if ((value ?? '').length > CHECKOUT_REMARK_MAX) {
    return `备注不能超过 ${CHECKOUT_REMARK_MAX} 字`
  }
  return null
}

/** 备注归一：去首尾空白，空串不提交（避免后端存空字符串）。 */
export function normalizeRemark(value: string): string | undefined {
  const text = (value ?? '').trim()
  return text.length > 0 ? text : undefined
}

export interface CheckoutPrecheck {
  isAuthenticated: boolean
  /** 课程详情加载成功且状态为 ON_SHELF */
  onShelf: boolean
  /** 课程详情是否仍在加载 */
  loading?: boolean
}

/** 提交前置校验：返回阻断原因，可提交返回 null。 */
export function checkoutBlockReason(state: CheckoutPrecheck): string | null {
  if (!state.isAuthenticated) {
    return '请先登录后再下单'
  }
  if (state.loading) {
    return '课程信息加载中，请稍候'
  }
  if (!state.onShelf) {
    return '课程未上架，暂不可下单'
  }
  return null
}
