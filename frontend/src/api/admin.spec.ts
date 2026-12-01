import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { fetchAdminOrders, fetchAdminUsers, fetchAuditLogs, refundOrder, updateUserRole, updateUserStatus } from './admin'
import { ApiError } from './errors'
import { http } from './http'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

function respond(data: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return {
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }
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

const USER_VO = {
  userId: 10002,
  username: 'bob',
  nickname: 'Bob',
  role: 'STUDENT',
  status: 'FROZEN',
  email: 'bo***@example.com',
  phone: '138****0000',
  major: '计算机科学与技术',
  updatedAt: '2026-11-30T10:00:00+08:00'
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

describe('管理端 API（F9 / §10）', () => {
  it('用户列表：GET /admin/users（keyword/role/status/分页）', async () => {
    respond({ records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 })
    await fetchAdminUsers({ keyword: 'bob', role: 'STUDENT', status: 'FROZEN', page: 1, pageSize: 10 })

    expect(lastConfig?.url).toBe('/admin/users')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({
      keyword: 'bob',
      role: 'STUDENT',
      status: 'FROZEN',
      page: 1,
      pageSize: 10
    })

    await fetchAdminUsers({ page: 2, pageSize: 20 })
    expect(lastConfig?.params).toEqual({ page: 2, pageSize: 20 })
  })

  it('用户状态变更：PATCH /admin/users/{id}/status，confirm=true 且返回用户 VO', async () => {
    respond(USER_VO)
    const updated = await updateUserStatus(10002, { status: 'FROZEN', reason: '违规', confirm: true })

    expect(lastConfig?.url).toBe('/admin/users/10002/status')
    expect(lastConfig?.method).toBe('patch')
    expect(bodyOf(lastConfig)).toEqual({ status: 'FROZEN', reason: '违规', confirm: true })
    expect(updated.userId).toBe(10002)
    expect(updated.status).toBe('FROZEN')
  })

  it('角色变更：PATCH /admin/users/{id}/role，confirm=true 且返回用户 VO', async () => {
    respond({ ...USER_VO, role: 'TEACHER' })
    const updated = await updateUserRole(10002, { role: 'TEACHER', reason: '教研室任命', confirm: true })

    expect(lastConfig?.url).toBe('/admin/users/10002/role')
    expect(lastConfig?.method).toBe('patch')
    expect(bodyOf(lastConfig)).toEqual({ role: 'TEACHER', reason: '教研室任命', confirm: true })
    expect(updated.role).toBe('TEACHER')
  })

  it('订单列表：GET /admin/orders（userId/courseId/status），不发送未实现的 from/to', async () => {
    respond({ records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 })
    await fetchAdminOrders({ userId: 10001, courseId: 20001, status: 'PAID', page: 1, pageSize: 10 })

    expect(lastConfig?.url).toBe('/admin/orders')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({
      userId: 10001,
      courseId: 20001,
      status: 'PAID',
      page: 1,
      pageSize: 10
    })
    expect(lastConfig?.params).not.toHaveProperty('from')
    expect(lastConfig?.params).not.toHaveProperty('to')
  })

  it('退款：POST /admin/orders/{id}/refund，金额为分且 confirm=true', async () => {
    respond({ orderId: 50001, orderNo: 'ORD1', userId: 10001, courseId: 20001, amountCent: 9900, status: 'REFUNDED', createdAt: '' })
    const detail = await refundOrder(50001, { amountCent: 9900, reason: '重复购买', confirm: true })

    expect(lastConfig?.url).toBe('/admin/orders/50001/refund')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({ amountCent: 9900, reason: '重复购买', confirm: true })
    expect(detail.status).toBe('REFUNDED')
  })

  it('审计日志：按契约 Query 调用；后端未注册时 404 → 3001（页面据此降级）', async () => {
    respond({ records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 })
    await fetchAuditLogs({ actorId: 10001, action: 'USER_FREEZE', targetType: 'USER', page: 1, pageSize: 10 })
    expect(lastConfig?.url).toBe('/admin/audit-logs')
    expect(lastConfig?.params).toEqual({
      actorId: 10001,
      action: 'USER_FREEZE',
      targetType: 'USER',
      page: 1,
      pageSize: 10
    })

    fail(404, { code: 3001, message: '资源不存在', data: null, traceId: 'trace-404' })
    const error = (await fetchAuditLogs({ page: 1, pageSize: 10 }).catch((caught) => caught)) as ApiError
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(3001)
    expect(error.httpStatus).toBe(404)
  })
})
