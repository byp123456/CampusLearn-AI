import type { OrderDetail, OrderStatus, OrderTimelineItem } from '@/api/types'
import { orderStatusMeta } from '@/config/orderOptions'

/**
 * 订单页行为判定（F7）—— 纯逻辑，便于单测。
 *
 * 状态机见 `Implements.md` §17.1：
 * `PENDING_PAYMENT → PAID → REFUNDING → REFUNDED`；`PENDING_PAYMENT → CANCELLED/EXPIRED`。
 */

/** 仅待支付可取消（§5.4；其余流转返回 4002）。 */
export function canCancelOrder(status: string | null | undefined): boolean {
  return status === 'PENDING_PAYMENT'
}

/** 模拟支付入口可见性（D-FE-04）：仅 local 环境 + 待支付订单。 */
export function canMockPayOrder(status: string | null | undefined, mockPayEnabled: boolean): boolean {
  return mockPayEnabled && status === 'PENDING_PAYMENT'
}

/** 仅已支付可退款（§5.6：PAID → REFUNDING → REFUNDED）。 */
export function canRefundOrder(status: string | null | undefined): boolean {
  return status === 'PAID'
}

/** 时间线标题：`待支付 → 已支付`（`fromStatus` 为空表示订单创建）。 */
export function timelineTitle(item: OrderTimelineItem): string {
  const to = orderStatusMeta(item.toStatus).label
  if (!item.fromStatus) {
    return `创建订单 · ${to}`
  }
  return `${orderStatusMeta(item.fromStatus).label} → ${to}`
}

/** 订单标题：优先详情快照，其次列表的 `courseTitle`。 */
export function orderCourseTitle(
  order: Pick<OrderDetail, 'courseSnapshot'> & { courseTitle?: string | null }
): string {
  return order.courseSnapshot?.title || order.courseTitle || '课程信息已失效'
}

/** 订单是否可以展示「查看详情」：所有状态都可查看（含已退款）。 */
export function orderStatusLabel(status: OrderStatus | string | null | undefined): string {
  return orderStatusMeta(status).label
}
