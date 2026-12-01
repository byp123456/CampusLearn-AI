import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { ApiError } from './errors'
import { http } from './http'
import { cancelOrder, createOrder, fetchOrderDetail, fetchOrders } from './order'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

interface ApiBody<T> {
  code: number
  message: string
  data: T
  traceId: string
}

function ok<T>(data: T): ApiBody<T> {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function respond(body: unknown, status = 200, headers: Record<string, string> = {}): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return { data: body, status, statusText: 'OK', headers, config }
  }
}

function fail(status: number, body: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: { status, statusText: '', data: body, headers: {}, config }
    })
  }
}

const ORDER_DETAIL = {
  orderId: 50001,
  orderNo: 'ORD202611300001',
  userId: 10001,
  courseId: 20001,
  courseSnapshot: { title: 'Java 后端实战', priceCent: 9900 },
  amountCent: 9900,
  status: 'PENDING_PAYMENT',
  expireAt: '2026-11-30T10:30:00+08:00',
  paidAt: null,
  cancelledAt: null,
  cancelReason: null,
  createdAt: '2026-11-30T10:00:00+08:00',
  payment: null,
  timeline: []
}

/** axios 在 adapter 前已把请求体序列化为 JSON 字符串。 */
function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('订单 API（§5）', () => {
  it('下单：POST /orders + Idempotency-Key 头，201 返回订单详情', async () => {
    respond(ok(ORDER_DETAIL), 201)

    const outcome = await createOrder({ courseId: 20001, remark: '周末班' }, '8f14e45f-ceea-467f-a123-6d1b6b1e2d3c')

    expect(lastConfig?.url).toBe('/orders')
    expect(lastConfig?.method).toBe('post')
    expect(lastConfig?.headers.get('Idempotency-Key')).toBe('8f14e45f-ceea-467f-a123-6d1b6b1e2d3c')
    expect(bodyOf(lastConfig)).toEqual({ courseId: 20001, remark: '周末班' })
    expect(outcome.order.orderId).toBe(50001)
    expect(outcome.replayed).toBe(false)
  })

  it('下单重放：响应头 Idempotent-Replay: true 被识别（§1.6）', async () => {
    respond(ok(ORDER_DETAIL), 201, { 'idempotent-replay': 'true' })

    const outcome = await createOrder({ courseId: 20001 }, 'repeat-key')
    expect(outcome.replayed).toBe(true)
    expect(outcome.order.orderNo).toBe('ORD202611300001')
  })

  it('下单失败：4001 转为 ApiError 并保留 traceId', async () => {
    fail(409, { code: 4001, message: '存在未支付订单，请勿重复下单', data: null, traceId: 'trace-4001' })

    const error = (await createOrder({ courseId: 20001 }, 'k').catch((caught) => caught)) as ApiError
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(4001)
    expect(error.message).toBe('存在未支付订单，请勿重复下单')
    expect(error.traceId).toBe('trace-4001')
  })

  it('我的订单：query 只带有效字段', async () => {
    respond(ok({ records: [], page: 2, pageSize: 10, total: 0, totalPages: 0 }))
    await fetchOrders({ page: 2, pageSize: 10, status: 'PAID' })
    expect(lastConfig?.url).toBe('/orders')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ page: 2, pageSize: 10, status: 'PAID' })

    await fetchOrders({ page: 1, pageSize: 10 })
    expect(lastConfig?.params).toEqual({ page: 1, pageSize: 10 })
  })

  it('订单详情与取消：路径与请求体对齐后端', async () => {
    respond(ok(ORDER_DETAIL))
    const detail = await fetchOrderDetail(7)
    expect(lastConfig?.url).toBe('/orders/7')
    expect(lastConfig?.method).toBe('get')
    expect(detail.orderId).toBe(50001)

    await cancelOrder(7)
    expect(lastConfig?.url).toBe('/orders/7/cancel')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({})

    await cancelOrder(7, '不想要了')
    expect(bodyOf(lastConfig)).toEqual({ reason: '不想要了' })
  })
})
