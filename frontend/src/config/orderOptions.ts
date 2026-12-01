import type { OrderStatus, Role, UserStatus } from '@/api/types'
import { ORDER_STATUSES, USER_STATUSES } from '@/api/types'
import { ROLE_LABELS } from './courseOptions'

/**
 * 订单/用户/角色状态展示配置（共享给 F7 订单页与 F9 管理端）。
 *
 * 枚举严格来自 `Implements.md` §17.2/§17.3，不在前端自造状态。
 */

export interface StatusMeta {
  label: string
  tagType: 'success' | 'info' | 'warning' | 'danger'
  /** 一句话说明（详情页/提示用） */
  hint: string
}

/** 订单状态机（§17.1）：PENDING_PAYMENT → PAID → REFUNDING → REFUNDED / CANCELLED / EXPIRED。 */
export const ORDER_STATUS_META: Readonly<Record<OrderStatus, StatusMeta>> = {
  PENDING_PAYMENT: {
    label: '待支付',
    tagType: 'warning',
    hint: '请在有效期内完成支付，超时后订单会自动关闭'
  },
  PAID: {
    label: '已支付',
    tagType: 'success',
    hint: '支付成功，可开始学习'
  },
  CANCELLED: {
    label: '已取消',
    tagType: 'info',
    hint: '订单已取消，可重新下单'
  },
  EXPIRED: {
    label: '已过期',
    tagType: 'info',
    hint: '超时未支付，订单已自动关闭'
  },
  REFUNDING: {
    label: '退款中',
    tagType: 'warning',
    hint: '退款处理中，请稍后查看'
  },
  REFUNDED: {
    label: '已退款',
    tagType: 'info',
    hint: '退款已完成'
  }
}

export const ORDER_STATUS_OPTIONS: ReadonlyArray<{ value: OrderStatus; label: string }> =
  ORDER_STATUSES.map((status) => ({ value: status, label: ORDER_STATUS_META[status].label }))

/** 枚举校验：URL/接口字符串是否为合法订单状态。 */
export function parseOrderStatus(value: unknown): OrderStatus | null {
  if (typeof value !== 'string') {
    return null
  }
  const normalized = value.trim().toUpperCase()
  return (ORDER_STATUSES as readonly string[]).includes(normalized) ? (normalized as OrderStatus) : null
}

/** 状态元信息（未知状态兜底，避免白屏）。 */
export function orderStatusMeta(status: string | null | undefined): StatusMeta {
  const parsed = parseOrderStatus(status)
  return parsed
    ? ORDER_STATUS_META[parsed]
    : { label: status ? String(status) : '未知', tagType: 'info', hint: '' }
}

/** 支付状态展示（后端 PaymentStatus 枚举名）。 */
export function paymentStatusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'SUCCESS':
      return '支付成功'
    case 'FAIL':
      return '支付失败'
    case 'PENDING':
      return '支付中'
    case 'REFUNDED':
      return '已退款'
    default:
      return status ? String(status) : '—'
  }
}

/** 用户状态机（§3.6）：ACTIVE ↔ FROZEN，ACTIVE/FROZEN → CANCELLED（终态）。 */
export const USER_STATUS_META: Readonly<Record<UserStatus, StatusMeta>> = {
  ACTIVE: { label: '正常', tagType: 'success', hint: '账号可正常登录' },
  FROZEN: { label: '已冻结', tagType: 'danger', hint: '账号被冻结，无法登录' },
  CANCELLED: { label: '已注销', tagType: 'info', hint: '账号已注销（终态，不可恢复）' }
}

export const USER_STATUS_OPTIONS: ReadonlyArray<{ value: UserStatus; label: string }> =
  USER_STATUSES.map((status) => ({ value: status, label: USER_STATUS_META[status].label }))

export function parseUserStatus(value: unknown): UserStatus | null {
  if (typeof value !== 'string') {
    return null
  }
  const normalized = value.trim().toUpperCase()
  return (USER_STATUSES as readonly string[]).includes(normalized) ? (normalized as UserStatus) : null
}

export function userStatusMeta(status: string | null | undefined): StatusMeta {
  const parsed = parseUserStatus(status)
  return parsed
    ? USER_STATUS_META[parsed]
    : { label: status ? String(status) : '未知', tagType: 'info', hint: '' }
}

/** 角色筛选下拉项（§1.4）。 */
export const ROLE_OPTIONS: ReadonlyArray<{ value: Role; label: string }> = (
  Object.keys(ROLE_LABELS) as Role[]
).map((role) => ({ value: role, label: ROLE_LABELS[role] }))
