import type { LocationQuery, LocationQueryRaw } from 'vue-router'

import type {
  AdminOrderListParams,
  AdminUserListParams,
  AuditLogListParams,
  OrderStatus,
  Role,
  UserStatus
} from '@/api/types'
import { ROLES } from '@/api/types'
import { parseOrderStatus, parseUserStatus } from '@/config/orderOptions'
import { buildPageQuery, parsePageQuery, readFirstQueryValue } from '@/utils/pagination'

/**
 * 管理端列表 URL ↔ 查询状态映射（F9）。
 *
 * - 用户列表：关键字/角色/状态 + 分页；
 * - 订单列表：用户 ID/课程 ID/状态 + 分页（后端未实现 from/to，前端不提供）；
 * - 审计日志：actor/action/targetType/时间区间 + 分页（接口未就绪时页面降级为说明空态）。
 */

const KEYWORD_MAX = 64
const ACTION_MAX = 64
const TARGET_TYPE_MAX = 32

/** 正整数（用户/课程 ID）：非法返回 undefined（不提交空/非法筛选）。 */
export function positiveIntOrUndefined(value: string | number | null | undefined): number | undefined {
  if (value === null || value === undefined) {
    return undefined
  }
  const raw = typeof value === 'number' ? value : Number(value.trim())
  if (!Number.isInteger(raw) || raw <= 0) {
    return undefined
  }
  return raw
}

function parseRole(value: unknown): Role | '' {
  const raw = readFirstQueryValue(value).trim().toUpperCase()
  return (ROLES as readonly string[]).includes(raw) ? (raw as Role) : ''
}

// ---------------------------------------------------------------------------
// 用户列表
// ---------------------------------------------------------------------------

export interface AdminUserQueryState {
  keyword: string
  role: Role | ''
  status: UserStatus | ''
  page: number
  pageSize: number
}

export function createDefaultAdminUserQuery(): AdminUserQueryState {
  return { keyword: '', role: '', status: '', page: 1, pageSize: 10 }
}

export function parseAdminUserQuery(query: LocationQuery): AdminUserQueryState {
  return {
    keyword: readFirstQueryValue(query.keyword).slice(0, KEYWORD_MAX),
    role: parseRole(query.role),
    status: parseUserStatus(readFirstQueryValue(query.status)) ?? '',
    ...parsePageQuery({ page: query.page, pageSize: query.pageSize })
  }
}

export function buildAdminUserQuery(state: AdminUserQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  const keyword = state.keyword.trim()
  if (keyword) {
    query.keyword = keyword
  }
  if (state.role) {
    query.role = state.role
  }
  if (state.status) {
    query.status = state.status
  }
  return { ...query, ...buildPageQuery(state) }
}

export function buildAdminUserParams(state: AdminUserQueryState): AdminUserListParams {
  return {
    keyword: state.keyword.trim() || undefined,
    role: state.role || undefined,
    status: state.status || undefined,
    ...parsePageQuery({ page: state.page, pageSize: state.pageSize })
  }
}

// ---------------------------------------------------------------------------
// 订单列表
// ---------------------------------------------------------------------------

export interface AdminOrderQueryState {
  /** 文本保留原样用于回显；提交时转正整数 */
  userId: string
  courseId: string
  status: OrderStatus | ''
  page: number
  pageSize: number
}

export function createDefaultAdminOrderQuery(): AdminOrderQueryState {
  return { userId: '', courseId: '', status: '', page: 1, pageSize: 10 }
}

export function parseAdminOrderQuery(query: LocationQuery): AdminOrderQueryState {
  return {
    userId: readFirstQueryValue(query.userId),
    courseId: readFirstQueryValue(query.courseId),
    status: parseOrderStatus(readFirstQueryValue(query.status)) ?? '',
    ...parsePageQuery({ page: query.page, pageSize: query.pageSize })
  }
}

export function buildAdminOrderQuery(state: AdminOrderQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  if (positiveIntOrUndefined(state.userId) !== undefined) {
    query.userId = state.userId.trim()
  }
  if (positiveIntOrUndefined(state.courseId) !== undefined) {
    query.courseId = state.courseId.trim()
  }
  if (state.status) {
    query.status = state.status
  }
  return { ...query, ...buildPageQuery(state) }
}

export function buildAdminOrderParams(state: AdminOrderQueryState): AdminOrderListParams {
  return {
    userId: positiveIntOrUndefined(state.userId),
    courseId: positiveIntOrUndefined(state.courseId),
    status: state.status || undefined,
    ...parsePageQuery({ page: state.page, pageSize: state.pageSize })
  }
}

// ---------------------------------------------------------------------------
// 审计日志
// ---------------------------------------------------------------------------

export interface AuditQueryState {
  actorId: string
  action: string
  targetType: string
  /** ISO-8601，含偏移，如 `2026-11-30T00:00:00+08:00` */
  from: string
  to: string
  page: number
  pageSize: number
}

export function createDefaultAuditQuery(): AuditQueryState {
  return { actorId: '', action: '', targetType: '', from: '', to: '', page: 1, pageSize: 10 }
}

export function parseAuditQuery(query: LocationQuery): AuditQueryState {
  return {
    actorId: readFirstQueryValue(query.actorId),
    action: readFirstQueryValue(query.action).slice(0, ACTION_MAX),
    targetType: readFirstQueryValue(query.targetType).slice(0, TARGET_TYPE_MAX),
    from: readFirstQueryValue(query.from),
    to: readFirstQueryValue(query.to),
    ...parsePageQuery({ page: query.page, pageSize: query.pageSize })
  }
}

export function buildAuditQuery(state: AuditQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  if (positiveIntOrUndefined(state.actorId) !== undefined) {
    query.actorId = state.actorId.trim()
  }
  if (state.action.trim()) {
    query.action = state.action.trim()
  }
  if (state.targetType.trim()) {
    query.targetType = state.targetType.trim()
  }
  if (state.from.trim()) {
    query.from = state.from.trim()
  }
  if (state.to.trim()) {
    query.to = state.to.trim()
  }
  return { ...query, ...buildPageQuery(state) }
}

/** ISO-8601 带偏移（契约 §1.9）；仅接受日期时间，不接受纯日期。 */
export function isIsoDateTime(value: string): boolean {
  const raw = value.trim()
  if (!raw) {
    return false
  }
  const pattern =
    /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?(\.\d{1,3})?(Z|[+-]\d{2}:\d{2})$/
  if (!pattern.test(raw)) {
    return false
  }
  return !Number.isNaN(Date.parse(raw))
}

/** 审计筛选前置校验：返回阻断原因列表（空数组表示可提交）。 */
export function auditQueryIssues(state: AuditQueryState): string[] {
  const issues: string[] = []
  if (state.actorId.trim() && positiveIntOrUndefined(state.actorId) === undefined) {
    issues.push('操作人 ID 需为正整数')
  }
  if (state.from.trim() && !isIsoDateTime(state.from)) {
    issues.push('开始时间需为 ISO-8601（含时区偏移），如 2026-11-30T00:00:00+08:00')
  }
  if (state.to.trim() && !isIsoDateTime(state.to)) {
    issues.push('结束时间需为 ISO-8601（含时区偏移），如 2026-11-30T23:59:59+08:00')
  }
  if (
    state.from.trim() &&
    state.to.trim() &&
    isIsoDateTime(state.from) &&
    isIsoDateTime(state.to) &&
    Date.parse(state.from) > Date.parse(state.to)
  ) {
    issues.push('开始时间不能晚于结束时间')
  }
  return issues
}

export function buildAuditParams(state: AuditQueryState): AuditLogListParams {
  return {
    actorId: positiveIntOrUndefined(state.actorId),
    action: state.action.trim() || undefined,
    targetType: state.targetType.trim() || undefined,
    from: state.from.trim() || undefined,
    to: state.to.trim() || undefined,
    ...parsePageQuery({ page: state.page, pageSize: state.pageSize })
  }
}
