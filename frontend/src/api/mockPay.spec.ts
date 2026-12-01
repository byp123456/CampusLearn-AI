import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from './http'
import { mockPayOrder } from './mockPay'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('local 模拟支付 API（D-FE-04）', () => {
  it('POST /orders/{id}/mock-pay 并返回更新后的订单详情', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      return {
        data: {
          code: 0,
          message: 'OK',
          data: {
            orderId: 50001,
            orderNo: 'ORD202611300001',
            userId: 10001,
            courseId: 20001,
            courseSnapshot: { title: 'Java 后端实战', priceCent: 9900 },
            amountCent: 9900,
            status: 'PAID',
            createdAt: '2026-11-30T10:00:00+08:00'
          },
          traceId: 'trace-ok'
        },
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }

    const detail = await mockPayOrder(50001)
    expect(lastConfig?.url).toBe('/orders/50001/mock-pay')
    expect(lastConfig?.method).toBe('post')
    expect(detail.status).toBe('PAID')
  })
})
