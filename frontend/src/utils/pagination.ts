import { PAGE_DEPTH_LIMIT, PAGE_SIZE_MAX } from '@/api/types'

/**
 * 分页工具（契约 §1.5）：`page ≥ 1`、`1 ≤ pageSize ≤ 100`、深翻页 `page * pageSize ≤ 10000`。
 *
 * F6–F9 的列表页（订单/管理端）统一使用本模块，避免各页各写一套边界收敛。
 */

/** 后端分页默认值（契约 §1.5 默认 10）。 */
export const DEFAULT_PAGE_SIZE = 10
/** 管理端/订单列表常用每页条数（上限 100）。 */
export const PAGE_SIZE_OPTIONS = [10, 20, 50, 100] as const

/** `page ≥ 1` 的整数；非法值回退 1。 */
export function clampPage(value: unknown): number {
  const parsed = typeof value === 'number' ? value : Number.parseInt(String(value ?? ''), 10)
  if (!Number.isFinite(parsed) || parsed < 1) {
    return 1
  }
  return Math.floor(parsed)
}

/** `1 ≤ pageSize ≤ 100`；非法值回退 `fallback`（默认 10）。 */
export function clampPageSize(value: unknown, fallback: number = DEFAULT_PAGE_SIZE): number {
  const parsed = typeof value === 'number' ? value : Number.parseInt(String(value ?? ''), 10)
  if (!Number.isFinite(parsed) || parsed < 1) {
    return fallback
  }
  return Math.min(Math.floor(parsed), PAGE_SIZE_MAX)
}

/** 深翻页上限下的最大页码（`page * pageSize ≤ 10000`）。 */
export function maxPageFor(pageSize: number): number {
  const size = clampPageSize(pageSize)
  return Math.max(1, Math.floor(PAGE_DEPTH_LIMIT / size))
}

/** 构造分页 URL query：默认值省略。 */
export function buildPageQuery(
  state: { page: number; pageSize: number },
  defaultPageSize: number = DEFAULT_PAGE_SIZE
): { page?: string; pageSize?: string } {
  const query: { page?: string; pageSize?: string } = {}
  const page = clampPage(state.page)
  const pageSize = clampPageSize(state.pageSize, defaultPageSize)
  if (page > 1) {
    query.page = String(page)
  }
  if (pageSize !== defaultPageSize) {
    query.pageSize = String(pageSize)
  }
  return query
}

/** 解析分页 URL query（数组取首值，非法值收敛）。 */
export function parsePageQuery(
  query: { page?: unknown; pageSize?: unknown },
  defaultPageSize: number = DEFAULT_PAGE_SIZE
): { page: number; pageSize: number } {
  return {
    page: clampPage(readFirst(query.page) || 1),
    pageSize: clampPageSize(readFirst(query.pageSize) || defaultPageSize, defaultPageSize)
  }
}

/** 读取 query 首值（Vue Router 同名参数可能是数组）。 */
export function readFirstQueryValue(value: unknown): string {
  return readFirst(value)
}

function readFirst(value: unknown): string {
  if (typeof value === 'string') {
    return value
  }
  if (typeof value === 'number' && Number.isFinite(value)) {
    return String(value)
  }
  if (Array.isArray(value)) {
    const first = value.find((item): item is string => typeof item === 'string')
    return first ?? ''
  }
  return ''
}
