import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { fetchCourseSalesStats } from './courseSales'
import { ApiError } from './errors'
import { http } from './http'

/**
 * M1.8 课程销售统计 API 测试（`GET /courses/{courseId}/sales/stats`，D-L-14）。
 */

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

const STATS = {
  courseId: 20001,
  paidOrderCount: 128,
  paidAmountCent: 12_672_000,
  refundedOrderCount: 3
}

function respond(body: unknown, status = 200): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return { data: body, status, statusText: 'OK', headers: {}, config }
  }
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('课程销售统计 API（M1.8）', () => {
  it('GET /courses/{id}/sales/stats 返回已支付订单/金额/退款数', async () => {
    respond({ code: 0, message: 'OK', data: STATS, traceId: 'trace-ok' })

    const stats = await fetchCourseSalesStats(20001)

    expect(lastConfig?.url).toBe('/courses/20001/sales/stats')
    expect(lastConfig?.method).toBe('get')
    expect(stats).toEqual(STATS)
  })

  it('403/2002 越权 → ApiError 保留 code 与 traceId', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      throw Object.assign(new Error('Request failed'), {
        isAxiosError: true,
        config,
        response: {
          status: 403,
          statusText: '',
          data: { code: 2002, message: '无权限执行该操作', data: null, traceId: 'trace-2002' },
          headers: {},
          config
        }
      })
    }

    const error = (await fetchCourseSalesStats(20001).catch((caught) => caught)) as ApiError

    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(2002)
    expect(error.traceId).toBe('trace-2002')
  })
})
