import axios, {
  type AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig
} from 'axios'

import { clearSession, getToken } from '@/utils/token'
import {
  ApiError,
  ErrorCodes,
  NETWORK_ERROR_CODE,
  TIMEOUT_ERROR_MESSAGE,
  messageForCode,
  resolveErrorMessage
} from './errors'
import { isApiResponseLike, normalizeFieldErrors, unwrap } from './response'
import type { ApiResponse } from './types'

/** API 基地址：开发期 `/api/v1` 由 Vite 代理到 8080（§1.1、FE-mvp §5.10）。 */
export const API_BASE_URL: string = import.meta.env.VITE_API_BASE_URL || '/api/v1'
/**
 * 统一超时（全局默认 15s，仅普通 JSON 请求）。
 *
 * 长耗时接口由调用方在单请求上覆写：文件上传 60s（`file.ts`）、
 * AI 答疑 30s（`ai.ts` 的 `AI_CHAT_TIMEOUT_MS`，G5 MAJ-05）。
 */
export const REQUEST_TIMEOUT_MS = 15_000

/** HTTP 状态 → 契约错误码兜底（响应体缺失或非契约格式时使用）。 */
const HTTP_STATUS_FALLBACK_CODE: Readonly<Record<number, number>> = {
  400: ErrorCodes.PARAM_INVALID,
  401: ErrorCodes.UNAUTHORIZED,
  403: ErrorCodes.FORBIDDEN,
  404: ErrorCodes.RESOURCE_NOT_FOUND,
  409: ErrorCodes.DUPLICATE_REQUEST,
  422: ErrorCodes.BUSINESS_RULE_VIOLATION,
  429: ErrorCodes.RATE_LIMITED,
  500: ErrorCodes.INTERNAL_ERROR,
  502: ErrorCodes.INTERNAL_ERROR,
  503: ErrorCodes.INTERNAL_ERROR
}

/** 登录/注册接口的 401 属于「账号密码错误」业务语义，不触发清 token + 跳登录。 */
function isCredentialEndpoint(url?: string): boolean {
  if (!url) {
    return false
  }
  return url.includes('/auth/login') || url.includes('/auth/register')
}

/**
 * M1.6：`PUT /users/me` 的「当前密码错误」与 token 失效共用 401/2001。
 *
 * 该场景属于业务校验失败，不应清空本地会话或跳登录；按后端固定文案识别，
 * 其余 401（token 过期/被吊销）仍走统一登出逻辑。
 */
export const CURRENT_PASSWORD_ERROR_MESSAGE = '当前密码错误'

export function isCurrentPasswordVerificationError(error: ApiError, url?: string): boolean {
  return (
    error.code === ErrorCodes.UNAUTHORIZED &&
    error.message.trim() === CURRENT_PASSWORD_ERROR_MESSAGE &&
    (!url || url.includes('/users/me'))
  )
}

function readHeader(headers: unknown, name: string): string | undefined {
  if (!headers || typeof headers !== 'object') {
    return undefined
  }
  const record = headers as Record<string, unknown> & { get?: (key: string) => unknown }
  const raw = typeof record.get === 'function' ? record.get(name) : record[name]
  if (Array.isArray(raw)) {
    return raw.length > 0 ? String(raw[0]) : undefined
  }
  if (raw === undefined || raw === null) {
    return undefined
  }
  return String(raw)
}

/** 解析 `Retry-After`：秒数或 HTTP-date（§1.7）。 */
export function parseRetryAfter(raw: string | undefined): number | undefined {
  if (!raw) {
    return undefined
  }
  const seconds = Number(raw)
  if (Number.isFinite(seconds) && seconds >= 0) {
    return Math.ceil(seconds)
  }
  const dateMs = Date.parse(raw)
  if (!Number.isNaN(dateMs)) {
    const diff = Math.ceil((dateMs - Date.now()) / 1000)
    return diff > 0 ? diff : 0
  }
  return undefined
}

/**
 * 是否 Axios 请求超时：无 HTTP 响应，且错误码为适配器超时码。
 *
 * - 浏览器 xhr 适配器：`ECONNABORTED`（`timeoutErrorMessage` 默认 `timeout of <ms>ms exceeded`）；
 * - Node http 适配器/开启 `clarifyTimeoutError`：`ETIMEDOUT`。
 *
 * 仅用于体验层文案细分（{@link TIMEOUT_ERROR_MESSAGE}），**不改变**错误码语义。
 */
export function isAxiosTimeout(error: AxiosError<unknown>): boolean {
  if (error.response) {
    return false
  }
  return error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT'
}

/** AxiosError → 统一 {@link ApiError}。 */
export function toApiError(error: AxiosError<unknown>): ApiError {
  const response = error.response
  if (!response) {
    if (isAxiosTimeout(error)) {
      // G5 MAJ-05：超时给「请求超时，请稍后重试」，不把 timeout/ECONNABORTED 技术细节暴露给用户。
      return new ApiError({
        code: NETWORK_ERROR_CODE,
        message: TIMEOUT_ERROR_MESSAGE,
        timeout: true,
        cause: error
      })
    }
    return new ApiError({
      code: NETWORK_ERROR_CODE,
      message: messageForCode(NETWORK_ERROR_CODE),
      cause: error
    })
  }

  const body = isApiResponseLike(response.data) ? response.data : undefined
  const httpStatus = response.status
  const traceId = body?.traceId || readHeader(response.headers, 'x-trace-id')
  const retryAfter =
    httpStatus === 429 ? parseRetryAfter(readHeader(response.headers, 'retry-after')) : undefined
  const code =
    typeof body?.code === 'number'
      ? body.code
      : (HTTP_STATUS_FALLBACK_CODE[httpStatus] ?? ErrorCodes.INTERNAL_ERROR)

  return new ApiError({
    code,
    message: resolveErrorMessage(code, body?.message, retryAfter),
    httpStatus,
    traceId,
    retryAfter,
    errors: normalizeFieldErrors(body?.errors),
    cause: error
  })
}

/** 401 处理回调：由 `main.ts` 注入（清 session + 跳登录），避免 http ↔ router 循环依赖。 */
export type UnauthorizedHandler = () => void
let unauthorizedHandler: UnauthorizedHandler | null = null

export function setUnauthorizedHandler(handler: UnauthorizedHandler | null): void {
  unauthorizedHandler = handler
}

export const http: AxiosInstance = axios.create({
  baseURL: API_BASE_URL,
  timeout: REQUEST_TIMEOUT_MS,
  headers: {
    Accept: 'application/json'
  }
})

http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = getToken()
  if (token) {
    config.headers.set('Authorization', `Bearer ${token}`)
  }
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    if (!axios.isAxiosError(error)) {
      return Promise.reject(error instanceof Error ? error : new Error(String(error)))
    }

    const apiError = toApiError(error)
    if (
      apiError.isUnauthorized &&
      !isCredentialEndpoint(error.config?.url) &&
      !isCurrentPasswordVerificationError(apiError, error.config?.url)
    ) {
      // §5.1：401 → 清 token + 跳登录；服务端仍是权限的唯一裁决方。
      clearSession()
      unauthorizedHandler?.()
    }
    return Promise.reject(apiError)
  }
)

/** 查询参数收敛：空串 / null / undefined 不进入 URL，避免后端把 `""` 当有效筛选。 */
export type QueryParams = Record<string, string | number | boolean | null | undefined>

export function compactParams(params: QueryParams): Record<string, string | number | boolean> {
  const result: Record<string, string | number | boolean> = {}
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') {
      continue
    }
    result[key] = value
  }
  return result
}

/** 统一响应元信息：HTTP 状态、traceId、幂等重放标记（契约 §1.6/§1.7）。 */
export interface ApiResponseMeta {
  status: number
  traceId?: string
  /** 下单重放：后端回传 `Idempotent-Replay: true`（§1.6） */
  idempotentReplay: boolean
}

export interface ApiResult<T> {
  data: T
  meta: ApiResponseMeta
}

/** 解析 `Idempotent-Replay` 头：`true`/`1` 视为重放。 */
export function isReplayHeader(raw: string | undefined): boolean {
  if (!raw) {
    return false
  }
  const value = raw.trim().toLowerCase()
  return value === 'true' || value === '1'
}

/**
 * 发起请求并解包统一响应，同时返回响应头元信息。
 *
 * 仅下单等需要区分「首次 / 幂等重放」的接口使用；普通页面用 {@link apiRequest}。
 *
 * @throws {ApiError} 统一响应非 0 / HTTP 非 2xx（由拦截器转换）/ 网络异常
 */
export async function apiRequestWithMeta<T>(config: AxiosRequestConfig): Promise<ApiResult<T>> {
  const response = await http.request<ApiResponse<T>>(config)
  const traceId = readHeader(response.headers, 'x-trace-id')
  const data = unwrap(response.data, {
    httpStatus: response.status,
    traceId
  })
  return {
    data,
    meta: {
      status: response.status,
      traceId: traceId || response.data?.traceId,
      idempotentReplay: isReplayHeader(readHeader(response.headers, 'idempotent-replay'))
    }
  }
}

/**
 * 发起请求并解包统一响应。
 *
 * @throws {ApiError} 统一响应非 0 / HTTP 非 2xx（由拦截器转换）/ 网络异常
 */
export async function apiRequest<T>(config: AxiosRequestConfig): Promise<T> {
  const result = await apiRequestWithMeta<T>(config)
  return result.data
}
