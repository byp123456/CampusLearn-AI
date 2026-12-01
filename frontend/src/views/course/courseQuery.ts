import type { LocationQuery, LocationQueryRaw } from 'vue-router'

import {
  COURSE_SORTS,
  DIFFICULTIES,
  PAGE_SIZE_MAX,
  type CourseListParams,
  type CourseSort,
  type Difficulty
} from '@/api/types'
import { yuanToCent } from '@/utils/money'

/**
 * 课程列表 URL ↔ 筛选状态映射（F4 核心逻辑，纯函数便于单测）。
 *
 * 约定：
 * - 筛选/排序/分页全部同步到 URL query，刷新与回退可复现（FE-mvp §5.5）；
 * - 页面默认值不写入 URL，保持地址简洁；
 * - `pageSize` 上限 100（契约 §1.5）；非法枚举回退默认值。
 */

export const DEFAULT_PAGE_SIZE = 12
export const PAGE_SIZE_OPTIONS = [12, 24, 48, 100] as const
export const DEFAULT_COURSE_SORT: CourseSort = 'hot'

export interface CourseListQueryState {
  keyword: string
  category: string
  major: string
  difficulty: Difficulty | ''
  /** 元，字符串原样保留用于回显；提交时转换为分 */
  minPriceYuan: string
  maxPriceYuan: string
  sort: CourseSort
  page: number
  pageSize: number
}

export function createDefaultCourseQuery(): CourseListQueryState {
  return {
    keyword: '',
    category: '',
    major: '',
    difficulty: '',
    minPriceYuan: '',
    maxPriceYuan: '',
    sort: DEFAULT_COURSE_SORT,
    page: 1,
    pageSize: DEFAULT_PAGE_SIZE
  }
}

function readFirst(value: LocationQuery[string] | unknown): string {
  if (typeof value === 'string') {
    return value
  }
  if (Array.isArray(value)) {
    const first = value.find((item): item is string => typeof item === 'string')
    return first ?? ''
  }
  return ''
}

/** page ≥ 1，非法值回退 1。 */
export function clampPage(value: unknown): number {
  const parsed = typeof value === 'number' ? value : Number.parseInt(String(value ?? ''), 10)
  if (!Number.isFinite(parsed) || parsed < 1) {
    return 1
  }
  return Math.floor(parsed)
}

/** 1 ≤ pageSize ≤ 100，非法值回退默认 12。 */
export function clampPageSize(value: unknown): number {
  const parsed = typeof value === 'number' ? value : Number.parseInt(String(value ?? ''), 10)
  if (!Number.isFinite(parsed) || parsed < 1) {
    return DEFAULT_PAGE_SIZE
  }
  return Math.min(Math.floor(parsed), PAGE_SIZE_MAX)
}

export function parseCourseQuery(query: LocationQuery): CourseListQueryState {
  const difficultyRaw = readFirst(query.difficulty)
  const difficulty = (DIFFICULTIES as readonly string[]).includes(difficultyRaw)
    ? (difficultyRaw as Difficulty)
    : ''
  const sortRaw = readFirst(query.sort)
  const sort = (COURSE_SORTS as readonly string[]).includes(sortRaw)
    ? (sortRaw as CourseSort)
    : DEFAULT_COURSE_SORT

  return {
    keyword: readFirst(query.keyword).slice(0, 64),
    category: readFirst(query.category).slice(0, 32),
    major: readFirst(query.major).slice(0, 64),
    difficulty,
    minPriceYuan: readFirst(query.minPrice),
    maxPriceYuan: readFirst(query.maxPrice),
    sort,
    page: clampPage(readFirst(query.page) || 1),
    pageSize: clampPageSize(readFirst(query.pageSize) || DEFAULT_PAGE_SIZE)
  }
}

/** 构造 URL query：默认值省略。 */
export function buildCourseQuery(state: CourseListQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  if (state.keyword.trim()) {
    query.keyword = state.keyword.trim()
  }
  if (state.category.trim()) {
    query.category = state.category.trim()
  }
  if (state.major.trim()) {
    query.major = state.major.trim()
  }
  if (state.difficulty) {
    query.difficulty = state.difficulty
  }
  if (state.minPriceYuan.trim()) {
    query.minPrice = state.minPriceYuan.trim()
  }
  if (state.maxPriceYuan.trim()) {
    query.maxPrice = state.maxPriceYuan.trim()
  }
  if (state.sort !== DEFAULT_COURSE_SORT) {
    query.sort = state.sort
  }
  if (state.page > 1) {
    query.page = String(state.page)
  }
  if (state.pageSize !== DEFAULT_PAGE_SIZE) {
    query.pageSize = String(state.pageSize)
  }
  return query
}

/** 构造 API 参数：元 → 分（非法值忽略，由 UI 先行提示）。 */
export function buildCourseApiParams(state: CourseListQueryState): CourseListParams {
  const minPrice = yuanToCent(state.minPriceYuan)
  const maxPrice = yuanToCent(state.maxPriceYuan)
  return {
    page: clampPage(state.page),
    pageSize: clampPageSize(state.pageSize),
    keyword: state.keyword.trim() || undefined,
    category: state.category.trim() || undefined,
    major: state.major.trim() || undefined,
    difficulty: state.difficulty || undefined,
    sort: state.sort,
    minPrice: minPrice ?? undefined,
    maxPrice: maxPrice ?? undefined
  }
}

/** 价格区间校验：格式（最多两位小数）与大小关系。 */
export function priceRangeIssue(state: Pick<CourseListQueryState, 'minPriceYuan' | 'maxPriceYuan'>): string | null {
  const minRaw = state.minPriceYuan.trim()
  const maxRaw = state.maxPriceYuan.trim()
  const min = yuanToCent(minRaw)
  const max = yuanToCent(maxRaw)
  if (minRaw && min === null) {
    return '最低价格式不正确，最多两位小数'
  }
  if (maxRaw && max === null) {
    return '最高价格式不正确，最多两位小数'
  }
  if (min !== null && max !== null && minRaw && maxRaw && min > max) {
    return '最低价不能高于最高价'
  }
  return null
}

export function hasActiveFilters(state: CourseListQueryState): boolean {
  return Boolean(
    state.keyword.trim() ||
      state.category.trim() ||
      state.major.trim() ||
      state.difficulty ||
      state.minPriceYuan.trim() ||
      state.maxPriceYuan.trim()
  )
}
