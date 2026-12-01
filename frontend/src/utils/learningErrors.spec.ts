import { describe, expect, it } from 'vitest'

import { ApiError, ErrorCodes, NETWORK_ERROR_CODE } from '@/api/errors'
import { describeLearningError } from './learningErrors'

function apiError(code: number, message = '', extra: Partial<{ retryAfter: number; traceId: string }> = {}) {
  return new ApiError({ code, message, ...extra })
}

describe('学习链路错误文案映射（§14 / M1.7）', () => {
  it('3003 未购买/未开通 → 引导去购买', () => {
    const info = describeLearningError(apiError(3003, 'whatever', { traceId: 'trace-3003' }))
    expect(info.kind).toBe('ENTITLEMENT')
    expect(info.message).toBe('请先购买/开通该课程')
    expect(info.action).toBe('PURCHASE')
    expect(info.code).toBe(3003)
    expect(info.traceId).toBe('trace-3003')
  })

  it('6001 限流 → 提示稍后再试（带 Retry-After 时给出秒数）', () => {
    const plain = describeLearningError(apiError(ErrorCodes.RATE_LIMITED))
    expect(plain.kind).toBe('RATE_LIMIT')
    expect(plain.message).toBe('操作过于频繁，请稍后再试')
    expect(plain.action).toBe('RETRY')

    const withRetryAfter = describeLearningError(apiError(ErrorCodes.RATE_LIMITED, '', { retryAfter: 42 }))
    expect(withRetryAfter.message).toContain('操作过于频繁')
    expect(withRetryAfter.message).toContain('42 秒后重试')
    expect(withRetryAfter.action).toBe('RETRY')
  })

  it('2002 越权 → 无权查看', () => {
    const info = describeLearningError(apiError(ErrorCodes.FORBIDDEN))
    expect(info.kind).toBe('FORBIDDEN')
    expect(info.message).toContain('无权查看')
    expect(info.action).toBe('BACK')
  })

  it('2001 未登录 → 去登录；3001 不存在 → 返回上一级', () => {
    expect(describeLearningError(apiError(ErrorCodes.UNAUTHORIZED))).toMatchObject({
      kind: 'UNAUTHORIZED',
      action: 'LOGIN'
    })
    expect(describeLearningError(apiError(ErrorCodes.RESOURCE_NOT_FOUND))).toMatchObject({
      kind: 'NOT_FOUND',
      action: 'BACK'
    })
  })

  it('1001/1002 参数非法 → 不引导跳转', () => {
    for (const code of [ErrorCodes.PARAM_INVALID, ErrorCodes.PAGINATION_INVALID]) {
      expect(describeLearningError(apiError(code))).toMatchObject({
        kind: 'PARAM_INVALID',
        action: 'NONE'
      })
    }
  })

  it('网络异常 → 可重试；未知异常不泄露内部细节', () => {
    expect(describeLearningError(apiError(NETWORK_ERROR_CODE))).toMatchObject({
      kind: 'NETWORK',
      action: 'RETRY',
      message: '网络异常，请检查网络连接后重试'
    })
    expect(describeLearningError(new Error('boom'))).toMatchObject({ kind: 'OTHER', message: 'boom' })
    expect(describeLearningError(undefined).message).toBe('请求失败，请稍后重试')
  })

  it('其余业务错误保留后端 message（服务端文案可直接展示）', () => {
    expect(describeLearningError(apiError(ErrorCodes.BUSINESS_RULE_VIOLATION, '课程已下架')).message).toBe(
      '课程已下架'
    )
  })
})
