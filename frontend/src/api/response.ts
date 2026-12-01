import { ApiError, ErrorCodes, resolveErrorMessage } from './errors'
import type { ApiResponse, FieldErrorItem } from './types'

/** 解包时的附加上下文：HTTP 状态码与响应头 traceId（§1.2 响应头与响应体应一致）。 */
export interface UnwrapOptions {
  httpStatus?: number
  /** 响应头 `X-Trace-Id`；响应体缺失时作为兜底 */
  traceId?: string
}

/** 判断是否为契约统一响应体（避免把 HTML 错误页当成业务响应）。 */
export function isApiResponseLike(value: unknown): value is ApiResponse<unknown> {
  return (
    typeof value === 'object' &&
    value !== null &&
    typeof (value as { code?: unknown }).code === 'number' &&
    typeof (value as { message?: unknown }).message === 'string'
  )
}

/** 收敛后端 `errors[]`：丢弃结构不合法的项，保留可展示明细。 */
export function normalizeFieldErrors(value: unknown): FieldErrorItem[] | undefined {
  if (!Array.isArray(value)) {
    return undefined
  }
  const items: FieldErrorItem[] = []
  for (const raw of value) {
    if (typeof raw !== 'object' || raw === null) {
      continue
    }
    const record = raw as Record<string, unknown>
    if (typeof record.field !== 'string' || typeof record.reason !== 'string') {
      continue
    }
    items.push({
      field: record.field,
      reason: record.reason,
      rejectedValue: typeof record.rejectedValue === 'string' ? record.rejectedValue : undefined
    })
  }
  return items.length > 0 ? items : undefined
}

/**
 * 统一响应解包：`code === 0` 返回 `data`，否则抛 {@link ApiError}。
 *
 * - 失败时保留 `traceId`：优先响应体，其次响应头（便于错误详情排障）；
 * - 参数校验失败保留 `errors[]`；
 * - HTTP 200 但 `code !== 0` 的异常响应同样视为失败（防御性，契约要求非 0 即错误）。
 */
export function unwrap<T>(body: ApiResponse<T> | null | undefined, options: UnwrapOptions = {}): T {
  if (!isApiResponseLike(body)) {
    throw new ApiError({
      code: ErrorCodes.INTERNAL_ERROR,
      message: '响应格式非法，请联系管理员',
      httpStatus: options.httpStatus,
      traceId: options.traceId
    })
  }

  if (body.code !== ErrorCodes.OK) {
    throw new ApiError({
      code: body.code,
      message: resolveErrorMessage(body.code, body.message),
      traceId: body.traceId || options.traceId,
      httpStatus: options.httpStatus,
      errors: normalizeFieldErrors(body.errors)
    })
  }

  return body.data as T
}
