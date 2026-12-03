import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AxiosError, InternalAxiosRequestConfig } from 'axios'

import { AUTH_STORAGE_KEY, saveSession } from '@/utils/token'
import { ApiError, ErrorCodes, NETWORK_ERROR_CODE } from './errors'
import {
  apiRequest,
  apiRequestWithMeta,
  compactParams,
  http,
  isReplayHeader,
  parseRetryAfter,
  setUnauthorizedHandler,
  toApiError
} from './http'

const originalAdapter = http.defaults.adapter

function mockErrorResponse(status: number, data: unknown, headers: Record<string, string> = {}): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const error = Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: { status, statusText: '', data, headers, config }
    })
    throw error
  }
}

function seedSession(): void {
  saveSession({
    token: 'token-abc',
    expiresAt: Date.now() + 60_000,
    user: { userId: 10001, nickname: 'Alice', role: 'STUDENT' }
  })
}

beforeEach(() => {
  window.localStorage.clear()
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  setUnauthorizedHandler(null)
  vi.restoreAllMocks()
})

describe('Axios 请求拦截器', () => {
  it('已登录时附加 Authorization: Bearer <token>', async () => {
    seedSession()
    let authorization: string | null = null
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      authorization = config.headers.get('Authorization') as string | null
      return {
        data: { code: 0, message: 'OK', data: { pong: true }, traceId: 'trace-ok' },
        status: 200,
        statusText: 'OK',
        headers: config.headers,
        config
      }
    }

    const result = await apiRequest<{ pong: boolean }>({ url: '/courses', method: 'GET' })
    expect(result).toEqual({ pong: true })
    expect(authorization).toBe('Bearer token-abc')
  })

  it('未登录时不附加 Authorization', async () => {
    let authorization: unknown = 'unset'
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      authorization = config.headers.get('Authorization')
      return {
        data: { code: 0, message: 'OK', data: null, traceId: 't' },
        status: 200,
        statusText: 'OK',
        headers: config.headers,
        config
      }
    }

    await apiRequest<null>({ url: '/courses', method: 'GET' })
    expect(authorization).toBeUndefined()
  })
})

describe('Axios 响应拦截器错误映射', () => {
  it('401（非登录接口）→ 清 token + 触发跳登录回调，保留 traceId', async () => {
    seedSession()
    const unauthorized = vi.fn()
    setUnauthorizedHandler(unauthorized)
    mockErrorResponse(
      401,
      { code: 2001, message: '未登录或登录已失效', data: null, traceId: 'trace-401' },
      { 'x-trace-id': 'trace-401' }
    )

    const error = await apiRequest({ url: '/courses', method: 'GET' }).catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(ApiError)
    const apiError = error as ApiError
    expect(apiError.code).toBe(ErrorCodes.UNAUTHORIZED)
    expect(apiError.traceId).toBe('trace-401')
    expect(apiError.httpStatus).toBe(401)
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
    expect(unauthorized).toHaveBeenCalledTimes(1)
  })

  it('登录接口 401 属于“账号或密码错误”，不清 token、不跳转', async () => {
    seedSession()
    const unauthorized = vi.fn()
    setUnauthorizedHandler(unauthorized)
    mockErrorResponse(401, { code: 2001, message: '账号或密码错误', data: null, traceId: 'trace-login' })

    const error = (await apiRequest({
      url: '/auth/login',
      method: 'POST',
      data: { account: 'alice', password: 'wrong' }
    }).catch((caught: unknown) => caught)) as ApiError

    expect(error.message).toBe('账号或密码错误')
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).not.toBeNull()
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('资料/密码修改的 401「当前密码错误」不清 token、不跳转（M1.6）', async () => {
    seedSession()
    const unauthorized = vi.fn()
    setUnauthorizedHandler(unauthorized)
    mockErrorResponse(401, {
      code: 2001,
      message: '当前密码错误',
      data: null,
      traceId: 'trace-current-password'
    })

    const error = (await apiRequest({
      url: '/users/me',
      method: 'PUT',
      data: { username: 'alice2027', currentPassword: 'wrong' }
    }).catch((caught: unknown) => caught)) as ApiError

    expect(error.code).toBe(ErrorCodes.UNAUTHORIZED)
    expect(error.message).toBe('当前密码错误')
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).not.toBeNull()
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('429 保留 Retry-After 并生成带秒数的文案', async () => {
    mockErrorResponse(
      429,
      { code: 6001, message: '请求过于频繁，请稍后再试', data: null, traceId: 'trace-429' },
      { 'retry-after': '30', 'x-trace-id': 'trace-429' }
    )

    const error = (await apiRequest({ url: '/auth/login', method: 'POST' }).catch(
      (caught: unknown) => caught
    )) as ApiError

    expect(error.code).toBe(ErrorCodes.RATE_LIMITED)
    expect(error.retryAfter).toBe(30)
    expect(error.message).toContain('30 秒')
    expect(error.traceId).toBe('trace-429')
  })

  it('非契约错误体（如网关 HTML）按 HTTP 状态兜底映射', async () => {
    mockErrorResponse(500, '<html>Internal Server Error</html>')
    const error = (await apiRequest({ url: '/courses', method: 'GET' }).catch(
      (caught: unknown) => caught
    )) as ApiError

    expect(error.code).toBe(ErrorCodes.INTERNAL_ERROR)
    expect(error.httpStatus).toBe(500)
    expect(error.message).toBe('服务内部异常，请稍后重试')
  })

  it('无响应（网络异常）映射为 NETWORK_ERROR', () => {
    const apiError = toApiError({ config: {}, response: undefined } as unknown as AxiosError)
    expect(apiError.code).toBe(NETWORK_ERROR_CODE)
    expect(apiError.message).toContain('网络异常')
  })

  it('请求超时（Axios ECONNABORTED，无响应）→ 友好超时文案 + isTimeout 细分', () => {
    const apiError = toApiError({
      config: {},
      response: undefined,
      code: 'ECONNABORTED',
      message: 'timeout of 15000ms exceeded'
    } as unknown as AxiosError)

    expect(apiError.code).toBe(NETWORK_ERROR_CODE)
    expect(apiError.isTimeout).toBe(true)
    expect(apiError.message).toBe('请求超时，请稍后重试')
    // 不把 Axios 技术细节暴露给用户
    expect(apiError.message).not.toContain('timeout')
    expect(apiError.message).not.toContain('ECONNABORTED')
  })

  it('Node http 适配器 ETIMEDOUT 同样细分为超时（保持 NETWORK_ERROR 错误码）', () => {
    const apiError = toApiError({
      config: {},
      response: undefined,
      code: 'ETIMEDOUT',
      message: 'timeout of 15000ms exceeded'
    } as unknown as AxiosError)

    expect(apiError.code).toBe(NETWORK_ERROR_CODE)
    expect(apiError.isTimeout).toBe(true)
    expect(apiError.message).toBe('请求超时，请稍后重试')
  })
})

describe('响应头解析与参数收敛', () => {  it('parseRetryAfter 支持秒数与 HTTP-date', () => {
    expect(parseRetryAfter('30')).toBe(30)
    expect(parseRetryAfter('0')).toBe(0)
    expect(parseRetryAfter(undefined)).toBeUndefined()
    expect(parseRetryAfter('abc')).toBeUndefined()
    const future = new Date(Date.now() + 60_000).toUTCString()
    expect(parseRetryAfter(future)).toBeGreaterThan(0)
  })

  it('compactParams 丢弃空值但保留 0 / false', () => {
    expect(
      compactParams({ page: 1, pageSize: 10, keyword: '', difficulty: null, flag: false, zero: 0 })
    ).toEqual({ page: 1, pageSize: 10, flag: false, zero: 0 })
  })
})

describe('幂等重放响应头（§1.6）', () => {
  it('isReplayHeader 仅识别 true/1（大小写不敏感）', () => {
    expect(isReplayHeader('true')).toBe(true)
    expect(isReplayHeader(' TRUE ')).toBe(true)
    expect(isReplayHeader('1')).toBe(true)
    expect(isReplayHeader('false')).toBe(false)
    expect(isReplayHeader('yes')).toBe(false)
    expect(isReplayHeader(undefined)).toBe(false)
  })

  it('apiRequestWithMeta 返回 HTTP 状态、traceId 与重放标记', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
      data: { code: 0, message: 'OK', data: { orderId: 1 }, traceId: 'body-trace' },
      status: 201,
      statusText: 'Created',
      headers: { 'idempotent-replay': 'true' },
      config
    })

    const result = await apiRequestWithMeta<{ orderId: number }>({ url: '/orders', method: 'POST' })
    expect(result.data).toEqual({ orderId: 1 })
    expect(result.meta).toEqual({ status: 201, traceId: 'body-trace', idempotentReplay: true })
  })

  it('无重放头时 idempotentReplay=false', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
      data: { code: 0, message: 'OK', data: null, traceId: 'trace-x' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })

    const result = await apiRequestWithMeta<null>({ url: '/orders', method: 'GET' })
    expect(result.meta.idempotentReplay).toBe(false)
    expect(result.meta.status).toBe(200)
  })
})
