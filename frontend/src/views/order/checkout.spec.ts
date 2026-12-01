import { describe, expect, it } from 'vitest'

import { ApiError, ErrorCodes } from '@/api/errors'
import {
  CHECKOUT_REMARK_MAX,
  checkoutBlockReason,
  describeCheckoutError,
  normalizeRemark,
  remarkIssue
} from './checkout'

function apiError(code: number, message: string, traceId = 'trace-1'): ApiError {
  return new ApiError({ code, message, traceId })
}

describe('下单错误码 → 文案/动作（AC-FE-06）', () => {
  it('4001 重复下单：引导去我的订单，复用幂等键（不重置）', () => {
    const info = describeCheckoutError(apiError(ErrorCodes.DUPLICATE_REQUEST, '存在未支付订单，请勿重复下单'))
    expect(info.code).toBe(4001)
    expect(info.message).toContain('4001')
    expect(info.recovery).toBe('view-orders')
    expect(info.resetKey).toBe(false)
    expect(info.detail).toBe('存在未支付订单，请勿重复下单')
    expect(info.traceId).toBe('trace-1')
  })

  it('4003 幂等键冲突：重置幂等键并允许原地重试', () => {
    const info = describeCheckoutError(
      apiError(ErrorCodes.IDEMPOTENCY_CONFLICT, '相同 Idempotency-Key 对应了不同请求体')
    )
    expect(info.code).toBe(4003)
    expect(info.resetKey).toBe(true)
    expect(info.recovery).toBe('retry')
    expect(info.message).toContain('幂等键')
    expect(info.detail).toContain('不同请求体')
  })

  it('5001 已购买/业务校验：引导查看订单', () => {
    const info = describeCheckoutError(apiError(ErrorCodes.BUSINESS_RULE_VIOLATION, '已购买该课程'))
    expect(info.code).toBe(5001)
    expect(info.recovery).toBe('view-orders')
    expect(info.detail).toBe('已购买该课程')
    expect(info.message).toContain('5001')
  })

  it('3002 未上架 → 刷新课程；2001 → 重新登录', () => {
    expect(describeCheckoutError(apiError(ErrorCodes.COURSE_NOT_ON_SHELF, '课程不存在或未上架')).recovery).toBe(
      'refresh'
    )
    expect(describeCheckoutError(apiError(ErrorCodes.UNAUTHORIZED, '登录已失效')).recovery).toBe('relogin')
  })

  it('非 ApiError（未知异常）不冒充契约码，可重试', () => {
    const info = describeCheckoutError(new Error('boom'))
    expect(info.code).toBe(0)
    expect(info.recovery).toBe('retry')
    expect(info.resetKey).toBe(false)
    expect(info.message).toBe('请求失败，请稍后重试')
  })

  it('未映射的 ApiError 使用后端 message', () => {
    const info = describeCheckoutError(apiError(ErrorCodes.RATE_LIMITED, '请求过于频繁，请在 30 秒后重试'))
    expect(info.message).toBe('请求过于频繁，请在 30 秒后重试')
    expect(info.resetKey).toBe(false)
  })
})

describe('下单前置校验与备注', () => {
  it('未登录/加载中/未上架分别阻断，正常状态放行', () => {
    expect(checkoutBlockReason({ isAuthenticated: false, onShelf: true })).toBe('请先登录后再下单')
    expect(checkoutBlockReason({ isAuthenticated: true, onShelf: true, loading: true })).toBe(
      '课程信息加载中，请稍候'
    )
    expect(checkoutBlockReason({ isAuthenticated: true, onShelf: false })).toBe('课程未上架，暂不可下单')
    expect(checkoutBlockReason({ isAuthenticated: true, onShelf: true })).toBeNull()
  })

  it('备注上限 200 字（与后端 @Size(max=200) 一致）', () => {
    expect(remarkIssue('a'.repeat(CHECKOUT_REMARK_MAX))).toBeNull()
    expect(remarkIssue('a'.repeat(CHECKOUT_REMARK_MAX + 1))).toContain('200')
    expect(normalizeRemark('  希望周末上课  ')).toBe('希望周末上课')
    expect(normalizeRemark('   ')).toBeUndefined()
    expect(normalizeRemark('')).toBeUndefined()
  })
})
