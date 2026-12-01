import { describe, expect, it } from 'vitest'

import {
  canCancelOrder,
  canMockPayOrder,
  canRefundOrder,
  orderCourseTitle,
  orderStatusLabel,
  timelineTitle
} from './orderStatus'

describe('订单状态展示映射（F7 / AC-FE-08）', () => {
  it('仅 PENDING_PAYMENT 可取消，其余状态返回 4002 由后端裁决', () => {
    expect(canCancelOrder('PENDING_PAYMENT')).toBe(true)
    for (const status of ['PAID', 'CANCELLED', 'EXPIRED', 'REFUNDING', 'REFUNDED'] as const) {
      expect(canCancelOrder(status)).toBe(false)
    }
  })

  it('模拟支付仅在 local 且待支付时可见（生产隐藏）', () => {
    expect(canMockPayOrder('PENDING_PAYMENT', true)).toBe(true)
    expect(canMockPayOrder('PENDING_PAYMENT', false)).toBe(false)
    expect(canMockPayOrder('PAID', true)).toBe(false)
    expect(canMockPayOrder(undefined, true)).toBe(false)
  })

  it('仅 PAID 可退款（PAID → REFUNDING → REFUNDED）', () => {
    expect(canRefundOrder('PAID')).toBe(true)
    expect(canRefundOrder('PENDING_PAYMENT')).toBe(false)
    expect(canRefundOrder('REFUNDED')).toBe(false)
  })

  it('时间线标题展示状态迁移，创建记录带前缀', () => {
    expect(
      timelineTitle({ fromStatus: null, toStatus: 'PENDING_PAYMENT', createdAt: '2026-11-30T10:00:00+08:00' })
    ).toBe('创建订单 · 待支付')
    expect(
      timelineTitle({
        fromStatus: 'PENDING_PAYMENT',
        toStatus: 'PAID',
        reason: '支付成功',
        createdAt: '2026-11-30T10:05:00+08:00'
      })
    ).toBe('待支付 → 已支付')
    expect(
      timelineTitle({
        fromStatus: 'REFUNDING',
        toStatus: 'REFUNDED',
        reason: '管理员退款',
        createdAt: '2026-11-30T11:00:00+08:00'
      })
    ).toBe('退款中 → 已退款')
  })

  it('订单标题优先详情快照，其次列表 courseTitle，缺失时兜底', () => {
    expect(orderCourseTitle({ courseSnapshot: { title: 'Java 后端实战', priceCent: 9900 } })).toBe(
      'Java 后端实战'
    )
    expect(orderCourseTitle({ courseSnapshot: null, courseTitle: '前端进阶' })).toBe('前端进阶')
    expect(orderCourseTitle({ courseSnapshot: null, courseTitle: null })).toBe('课程信息已失效')
  })

  it('orderStatusLabel 覆盖 6 个契约状态', () => {
    expect(orderStatusLabel('PENDING_PAYMENT')).toBe('待支付')
    expect(orderStatusLabel('PAID')).toBe('已支付')
    expect(orderStatusLabel('CANCELLED')).toBe('已取消')
    expect(orderStatusLabel('EXPIRED')).toBe('已过期')
    expect(orderStatusLabel('REFUNDING')).toBe('退款中')
    expect(orderStatusLabel('REFUNDED')).toBe('已退款')
  })
})
