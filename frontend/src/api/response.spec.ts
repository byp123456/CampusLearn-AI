import { describe, expect, it } from 'vitest'

import { ApiError, ErrorCodes, rateLimitMessage, resolveErrorMessage } from './errors'
import { isApiResponseLike, normalizeFieldErrors, unwrap } from './response'
import type { ApiResponse } from './types'

function ok<T>(data: T, traceId = 'trace-ok'): ApiResponse<T> {
  return { code: 0, message: 'OK', data, traceId }
}

describe('统一响应解包', () => {
  it('code=0 返回 data', () => {
    expect(unwrap(ok({ total: 3 }))).toEqual({ total: 3 })
  })

  it('code=0 且 data 为 null 时返回 null（如退出登录）', () => {
    expect(unwrap<null>(ok(null))).toBeNull()
  })

  it('缺少响应体时抛 7001，并保留响应头 traceId', () => {
    try {
      unwrap(undefined, { httpStatus: 502, traceId: 'trace-header' })
      throw new Error('应当抛错')
    } catch (error) {
      expect(error).toBeInstanceOf(ApiError)
      const apiError = error as ApiError
      expect(apiError.code).toBe(ErrorCodes.INTERNAL_ERROR)
      expect(apiError.traceId).toBe('trace-header')
      expect(apiError.httpStatus).toBe(502)
    }
  })

  it('HTTP 200 但 code!=0 也按业务失败处理', () => {
    const response: ApiResponse<null> = {
      code: ErrorCodes.BUSINESS_RULE_VIOLATION,
      message: '已购买该课程',
      data: null,
      traceId: 'trace-5001'
    }
    expect(() => unwrap(response, { httpStatus: 200 })).toThrowError(ApiError)
    try {
      unwrap(response, { httpStatus: 200 })
    } catch (error) {
      const apiError = error as ApiError
      expect(apiError.code).toBe(5001)
      expect(apiError.message).toBe('已购买该课程')
      expect(apiError.traceId).toBe('trace-5001')
    }
  })
})

describe('错误码映射与 traceId 保留', () => {
  const codeCases: Array<[number, string]> = [
    [1001, '参数校验失败'],
    [2001, '未登录'],
    [2002, '无权限'],
    [2003, '冻结'],
    [3001, '资源不存在'],
    [4001, '重复提交'],
    [4002, '当前状态不允许'],
    [4003, '请求冲突'],
    [5001, '业务校验失败'],
    [6001, '请求过于频繁']
  ]

  it.each(codeCases)('%i 映射为可展示文案（%s）', (code, keyword) => {
    const message = resolveErrorMessage(code)
    expect(message).toContain(keyword)
  })

  it('后端 message 优先于前端兜底文案', () => {
    expect(resolveErrorMessage(2001, '账号或密码错误')).toBe('账号或密码错误')
    expect(resolveErrorMessage(2001, '   ')).toContain('未登录')
  })

  it('429 使用 Retry-After 秒数生成明确文案', () => {
    expect(rateLimitMessage(30)).toBe('请求过于频繁，请在 30 秒后重试')
    expect(rateLimitMessage(undefined)).toBe('请求过于频繁，请稍后再试')
  })

  it('unwrap 保留 errors[] 明细与响应体 traceId（优先于响应头）', () => {
    const response: ApiResponse<null> = {
      code: ErrorCodes.PARAM_INVALID,
      message: '参数校验失败',
      data: null,
      traceId: 'trace-body',
      errors: [
        { field: 'email', reason: '格式非法', rejectedValue: 'ab@' },
        { field: 'password', reason: '强度不足' }
      ]
    }
    try {
      unwrap(response, { httpStatus: 400, traceId: 'trace-header' })
    } catch (error) {
      const apiError = error as ApiError
      expect(apiError.traceId).toBe('trace-body')
      expect(apiError.errors).toHaveLength(2)
      expect(apiError.detailText).toBe('email: 格式非法；password: 强度不足')
    }
  })

  it('errors[] 结构非法时被过滤，不产生空数组', () => {
    expect(normalizeFieldErrors(undefined)).toBeUndefined()
    expect(normalizeFieldErrors([null, { field: 'x' }, { field: 'y', reason: 'bad' }])).toEqual([
      { field: 'y', reason: 'bad', rejectedValue: undefined }
    ])
  })

  it('isApiResponseLike 拒绝 HTML 错误页等非契约响应', () => {
    expect(isApiResponseLike('<html></html>')).toBe(false)
    expect(isApiResponseLike({ code: 0 })).toBe(false)
    expect(isApiResponseLike({ code: 0, message: 'OK', data: null, traceId: 't' })).toBe(true)
  })
})
