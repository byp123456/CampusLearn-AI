import type { FieldErrorItem } from './types'

/**
 * 错误码与用户可读文案 —— 逐行对齐 `Implements.md` §14「错误码总表」。
 * 红线：不在前端自造 code；文案允许与后端 message 不同，但语义必须一致。
 */
export const ErrorCodes = {
  OK: 0,
  PARAM_INVALID: 1001,
  PAGINATION_INVALID: 1002,
  /** §14 认证：未登录 / Token 失效 / 账号密码错误 */
  UNAUTHORIZED: 2001,
  /** §14 权限：无权限 / 越权 */
  FORBIDDEN: 2002,
  /** §14 认证：用户被冻结 */
  USER_FROZEN: 2003,
  RESOURCE_NOT_FOUND: 3001,
  COURSE_NOT_ON_SHELF: 3002,
  /** §14 / §19.2：未购买/未开通学习（HTTP 403） */
  LEARNING_NOT_ENTITLED: 3003,
  DUPLICATE_REQUEST: 4001,
  ORDER_STATE_ILLEGAL: 4002,
  IDEMPOTENCY_CONFLICT: 4003,
  BUSINESS_RULE_VIOLATION: 5001,
  RATE_LIMITED: 6001,
  INTERNAL_ERROR: 7001,
  AI_UNAVAILABLE: 7002,
  AI_DEPENDENCY_TIMEOUT: 7003
} as const

/** 非契约码：网络不可达（无 HTTP 响应）。前端本地合成，仅用于体验层提示。 */
export const NETWORK_ERROR_CODE = -1

/**
 * Axios 请求超时的统一友好文案（无 HTTP 响应，前端本地合成，沿用
 * {@link NETWORK_ERROR_CODE}，由 `ApiError.isTimeout` 细分语义）。
 *
 * 不展示 `timeout of 30000ms exceeded`/`ECONNABORTED` 等技术细节。
 */
export const TIMEOUT_ERROR_MESSAGE = '请求超时，请稍后重试'

export const DEFAULT_ERROR_MESSAGE = '请求失败，请稍后重试'

/** 错误码 → 默认用户可读文案。与后端 `ErrorCode#getDefaultMessage()` 语义一致。 */
export const ERROR_MESSAGES: Readonly<Record<number, string>> = {
  [ErrorCodes.OK]: 'OK',
  [ErrorCodes.PARAM_INVALID]: '参数校验失败，请检查输入',
  [ErrorCodes.PAGINATION_INVALID]: '分页参数非法',
  [ErrorCodes.UNAUTHORIZED]: '未登录或登录已失效，请重新登录',
  [ErrorCodes.FORBIDDEN]: '无权限执行该操作',
  [ErrorCodes.USER_FROZEN]: '账号已被冻结，请联系管理员',
  [ErrorCodes.RESOURCE_NOT_FOUND]: '资源不存在',
  [ErrorCodes.COURSE_NOT_ON_SHELF]: '课程不存在或未上架',
  [ErrorCodes.LEARNING_NOT_ENTITLED]: '请先购买/开通该课程',
  [ErrorCodes.DUPLICATE_REQUEST]: '重复提交，请勿重复操作',
  [ErrorCodes.ORDER_STATE_ILLEGAL]: '当前状态不允许该操作',
  [ErrorCodes.IDEMPOTENCY_CONFLICT]: '请求冲突，请刷新后重试',
  [ErrorCodes.BUSINESS_RULE_VIOLATION]: '业务校验失败',
  [ErrorCodes.RATE_LIMITED]: '请求过于频繁，请稍后再试',
  [ErrorCodes.INTERNAL_ERROR]: '服务内部异常，请稍后重试',
  [ErrorCodes.AI_UNAVAILABLE]: 'AI 服务暂不可用',
  [ErrorCodes.AI_DEPENDENCY_TIMEOUT]: '依赖服务超时，请稍后重试',
  [NETWORK_ERROR_CODE]: '网络异常，请检查网络连接后重试'
}

export function messageForCode(code: number): string {
  return ERROR_MESSAGES[code] ?? DEFAULT_ERROR_MESSAGE
}

/** §1.7 限流文案：带 `Retry-After` 秒数时给出明确等待时间。 */
export function rateLimitMessage(retryAfterSeconds?: number): string {
  if (typeof retryAfterSeconds === 'number' && Number.isFinite(retryAfterSeconds) && retryAfterSeconds > 0) {
    return `请求过于频繁，请在 ${Math.ceil(retryAfterSeconds)} 秒后重试`
  }
  return messageForCode(ErrorCodes.RATE_LIMITED)
}

/**
 * 统一错误文案优先级：
 * 1. 429 限流 → 带 `Retry-After` 的明确文案；
 * 2. 后端返回的 `message`（契约要求可直接展示）；
 * 3. 前端按错误码兜底。
 */
export function resolveErrorMessage(
  code: number,
  serverMessage?: string | null,
  retryAfterSeconds?: number
): string {
  if (code === ErrorCodes.RATE_LIMITED) {
    return rateLimitMessage(retryAfterSeconds)
  }
  const trimmed = serverMessage?.trim()
  if (trimmed) {
    return trimmed
  }
  return messageForCode(code)
}

export interface ApiErrorOptions {
  code: number
  message: string
  httpStatus?: number
  /** 保留 traceId，供错误详情展示（FE-mvp §5.7） */
  traceId?: string
  errors?: FieldErrorItem[]
  /** 429 响应头 `Retry-After`（秒） */
  retryAfter?: number
  /** 是否 Axios 请求超时（无 HTTP 响应）；仅用于体验层细分文案，不改变错误码 */
  timeout?: boolean
  cause?: unknown
}

/**
 * 统一的业务/HTTP 错误对象。
 *
 * 所有 API 失败最终都归一为本类型，页面只需展示 `message`，排障时读取 `traceId`。
 */
export class ApiError extends Error {
  readonly code: number
  readonly httpStatus?: number
  readonly traceId?: string
  readonly errors?: FieldErrorItem[]
  readonly retryAfter?: number
  /** 是否 Axios 请求超时（无 HTTP 响应；code 仍为 {@link NETWORK_ERROR_CODE}） */
  readonly timeout: boolean

  constructor(options: ApiErrorOptions) {
    super(options.message)
    this.name = 'ApiError'
    this.code = options.code
    this.httpStatus = options.httpStatus
    this.traceId = options.traceId
    this.errors = options.errors
    this.retryAfter = options.retryAfter
    this.timeout = options.timeout === true
    if (options.cause !== undefined) {
      ;(this as { cause?: unknown }).cause = options.cause
    }
  }

  /** 未登录 / Token 失效（2001）。 */
  get isUnauthorized(): boolean {
    return this.code === ErrorCodes.UNAUTHORIZED
  }

  get isForbidden(): boolean {
    return this.code === ErrorCodes.FORBIDDEN
  }

  get isRateLimited(): boolean {
    return this.code === ErrorCodes.RATE_LIMITED
  }

  get isNetworkError(): boolean {
    return this.code === NETWORK_ERROR_CODE
  }

  /** 是否请求超时（Axios timeout，无 HTTP 响应）：用于给「请求超时」而非「网络异常」文案。 */
  get isTimeout(): boolean {
    return this.timeout
  }

  /** 未购买/未开通学习（3003，§19.2）。 */
  get isLearningNotEntitled(): boolean {
    return this.code === ErrorCodes.LEARNING_NOT_ENTITLED
  }

  /** 参数校验明细（如 `username: 长度应为 4–32`），无明细时为 undefined。 */
  get detailText(): string | undefined {
    if (!this.errors || this.errors.length === 0) {
      return undefined
    }
    return this.errors.map((item) => `${item.field}: ${item.reason}`).join('；')
  }
}

export function isApiError(value: unknown): value is ApiError {
  return value instanceof ApiError
}

/**
 * M1.8 章节软删除二次确认文案（后端 422/5001）。
 *
 * 课程已有学习者时，首次 `DELETE /courses/{id}/chapters/{chapterId}` 返回 5001
 * 「需二次确认」；前端确认后以 `force=true` 重试（软删除，学习进度保留）。
 */
export const CHAPTER_FORCE_DELETE_MESSAGE =
  '该课程已有学习者：删除为软删除，学习进度会保留，确认继续删除？'

/**
 * 是否「章节删除需二次确认」错误。
 *
 * 契约：HTTP 422 / code 5001；兼容后端 message 中的「二次确认 / force」语义。
 * 其余 5001（乐观锁冲突等）不误判为删除确认。
 */
export function isChapterForceDeleteRequired(error: unknown): boolean {
  if (!isApiError(error) || error.code !== ErrorCodes.BUSINESS_RULE_VIOLATION) {
    return false
  }
  return error.httpStatus === 422 || /二次确认|force/i.test(error.message)
}

/** 任意异常 → 可展示文案；非 ApiError 不泄露内部细节。 */
export function toUserMessage(error: unknown): string {
  if (isApiError(error)) {
    return error.message
  }
  return DEFAULT_ERROR_MESSAGE
}
