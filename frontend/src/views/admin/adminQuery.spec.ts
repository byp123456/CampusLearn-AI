import { describe, expect, it } from 'vitest'
import type { LocationQuery } from 'vue-router'

import {
  auditQueryIssues,
  buildAdminOrderParams,
  buildAdminOrderQuery,
  buildAdminUserParams,
  buildAdminUserQuery,
  buildAuditParams,
  buildAuditQuery,
  createDefaultAdminOrderQuery,
  createDefaultAdminUserQuery,
  createDefaultAuditQuery,
  isIsoDateTime,
  parseAdminOrderQuery,
  parseAdminUserQuery,
  parseAuditQuery,
  positiveIntOrUndefined
} from './adminQuery'

function queryOf(values: Record<string, unknown>): LocationQuery {
  return values as unknown as LocationQuery
}

describe('管理端列表参数映射（F9）', () => {
  it('positiveIntOrUndefined 仅接受正整数', () => {
    expect(positiveIntOrUndefined('12')).toBe(12)
    expect(positiveIntOrUndefined(' 7 ')).toBe(7)
    expect(positiveIntOrUndefined(9)).toBe(9)
    expect(positiveIntOrUndefined('0')).toBeUndefined()
    expect(positiveIntOrUndefined('-1')).toBeUndefined()
    expect(positiveIntOrUndefined('1.5')).toBeUndefined()
    expect(positiveIntOrUndefined('abc')).toBeUndefined()
    expect(positiveIntOrUndefined('')).toBeUndefined()
    expect(positiveIntOrUndefined(undefined)).toBeUndefined()
  })

  it('用户列表：解析/构造/API 参数', () => {
    const parsed = parseAdminUserQuery(
      queryOf({ keyword: 'alice', role: 'ADMIN', status: 'FROZEN', page: '2', pageSize: '20' })
    )
    expect(parsed).toEqual({ keyword: 'alice', role: 'ADMIN', status: 'FROZEN', page: 2, pageSize: 20 })
    expect(parseAdminUserQuery(queryOf({ role: 'HACKER', status: 'DELETED' }))).toEqual(
      createDefaultAdminUserQuery()
    )
    expect(buildAdminUserQuery({ keyword: '  alice ', role: '', status: '', page: 1, pageSize: 10 })).toEqual({
      keyword: 'alice'
    })
    expect(buildAdminUserParams(createDefaultAdminUserQuery())).toEqual({
      keyword: undefined,
      role: undefined,
      status: undefined,
      page: 1,
      pageSize: 10
    })
  })

  it('订单列表：非法 userId/courseId 不进入 URL 与请求', () => {
    const state = parseAdminOrderQuery(queryOf({ userId: '12', courseId: 'abc', status: 'PAID' }))
    expect(state).toEqual({ userId: '12', courseId: 'abc', status: 'PAID', page: 1, pageSize: 10 })
    expect(buildAdminOrderQuery(state)).toEqual({ userId: '12', status: 'PAID' })
    expect(buildAdminOrderParams(state)).toEqual({
      userId: 12,
      courseId: undefined,
      status: 'PAID',
      page: 1,
      pageSize: 10
    })
    expect(buildAdminOrderParams(createDefaultAdminOrderQuery()).userId).toBeUndefined()
  })

  it('审计日志：ISO-8601 时间校验', () => {
    expect(isIsoDateTime('2026-11-30T00:00:00+08:00')).toBe(true)
    expect(isIsoDateTime('2026-11-30T00:00:00Z')).toBe(true)
    expect(isIsoDateTime('2026-11-30T00:00:00.123+08:00')).toBe(true)
    expect(isIsoDateTime('2026-11-30')).toBe(false)
    expect(isIsoDateTime('2026-11-30T00:00:00')).toBe(false)
    expect(isIsoDateTime('2026-13-01T00:00:00+08:00')).toBe(false)
    expect(isIsoDateTime('')).toBe(false)
  })

  it('审计日志：筛选问题与请求参数', () => {
    const state = parseAuditQuery(
      queryOf({
        actorId: '10001',
        action: 'USER_FREEZE',
        targetType: 'USER',
        from: '2026-11-30T00:00:00+08:00',
        to: '2026-11-30T23:59:59+08:00',
        page: '2'
      })
    )
    expect(auditQueryIssues(state)).toEqual([])
    expect(buildAuditParams(state)).toEqual({
      actorId: 10001,
      action: 'USER_FREEZE',
      targetType: 'USER',
      from: '2026-11-30T00:00:00+08:00',
      to: '2026-11-30T23:59:59+08:00',
      page: 2,
      pageSize: 10
    })
    expect(buildAuditQuery(state)).toEqual({
      actorId: '10001',
      action: 'USER_FREEZE',
      targetType: 'USER',
      from: '2026-11-30T00:00:00+08:00',
      to: '2026-11-30T23:59:59+08:00',
      page: '2'
    })
  })

  it('审计日志：非法 ID / 时间格式 / 区间倒置被拦截', () => {
    const issues = auditQueryIssues({
      ...createDefaultAuditQuery(),
      actorId: 'abc',
      from: '2026-11-30',
      to: '2026-11-30T00:00:00'
    })
    expect(issues).toHaveLength(3)
    expect(issues[0]).toContain('操作人 ID')
    expect(issues[1]).toContain('开始时间')
    expect(issues[2]).toContain('结束时间')

    const reversed = auditQueryIssues({
      ...createDefaultAuditQuery(),
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-11-30T00:00:00+08:00'
    })
    expect(reversed).toEqual(['开始时间不能晚于结束时间'])
  })

  it('空审计状态不产生请求参数', () => {
    expect(buildAuditParams(createDefaultAuditQuery())).toEqual({
      actorId: undefined,
      action: undefined,
      targetType: undefined,
      from: undefined,
      to: undefined,
      page: 1,
      pageSize: 10
    })
  })
})
