import { apiRequest, apiRequestWithMeta, compactParams } from './http'
import type {
  CreateOrderRequest,
  OrderDetail,
  OrderListParams,
  OrderSummary,
  PageResult
} from './types'

/**
 * §5 订单模块（F6/F7）。
 *
 * 契约核对（M1 后端已实现）：
 * - `POST /orders`：201；`Idempotency-Key` 必填；重放时响应头 `Idempotent-Replay: true`；
 * - `GET /orders`、`GET /orders/{orderId}`、`POST /orders/{orderId}/cancel`；
 * - `POST /orders/{orderId}/mock-pay`（仅 local profile）单独在 `@/api/mockPay`，
 *   订单详情页只在 local 环境动态导入，避免生产构建携带模拟支付入口（D-FE-04）。
 */

/**
 * 下单结果：后端返回完整订单详情 + 是否命中幂等重放。
 *
 * 重放语义（§1.6）：同 Key + 同请求体 → 返回首次结果并带 `Idempotent-Replay: true`；
 * 页面据此提示「已返回首次下单结果」，不重复创建订单。
 */
export interface OrderCreateOutcome {
  order: OrderDetail
  replayed: boolean
}

/** §5.1 创建订单（ORDER-01/02）；`Idempotency-Key` 必须为 UUID v4。 */
export async function createOrder(
  payload: CreateOrderRequest,
  idempotencyKey: string
): Promise<OrderCreateOutcome> {
  const result = await apiRequestWithMeta<OrderDetail>({
    url: '/orders',
    method: 'POST',
    data: payload,
    headers: {
      'Idempotency-Key': idempotencyKey
    }
  })
  return { order: result.data, replayed: result.meta.idempotentReplay }
}

/** §5.2 我的订单（ORDER-04）。 */
export function fetchOrders(params: OrderListParams): Promise<PageResult<OrderSummary>> {
  return apiRequest<PageResult<OrderSummary>>({
    url: '/orders',
    method: 'GET',
    params: compactParams({
      page: params.page,
      pageSize: params.pageSize,
      status: params.status
    })
  })
}

/** §5.3 订单详情（ORDER-04，本人/ADMIN）；越权 2002。 */
export function fetchOrderDetail(orderId: number): Promise<OrderDetail> {
  return apiRequest<OrderDetail>({
    url: `/orders/${orderId}`,
    method: 'GET'
  })
}

/** §5.4 取消订单（ORDER-03，本人/ADMIN）；非法流转返回 4002。 */
export function cancelOrder(orderId: number, reason?: string): Promise<OrderDetail> {
  return apiRequest<OrderDetail>({
    url: `/orders/${orderId}/cancel`,
    method: 'POST',
    data: reason ? { reason } : {}
  })
}
