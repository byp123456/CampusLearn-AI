import type { LocationQuery, LocationQueryRaw } from 'vue-router'

import type {
  LearningCourseListParams,
  LearningRecordListParams,
  LearningRecordType,
  LearningStatusFilter
} from '@/api/types'
import { parseLearningRecordType, parseLearningStatusFilter } from '@/config/learningOptions'
import { buildPageQuery, parsePageQuery, readFirstQueryValue } from '@/utils/pagination'

/**
 * 学习模块 URL ↔ 查询状态映射（M1.7）。
 *
 * 与课程/订单列表一致：筛选与分页同步到 URL（FE-mvp §5.5），默认值省略，
 * 刷新/分享后可复现同一筛选结果。
 */

/** 「我的学习」列表查询状态。 */
export interface LearningListQueryState {
  /** 默认 ALL（不筛选） */
  status: LearningStatusFilter
  page: number
  pageSize: number
}

export function createDefaultLearningQuery(): LearningListQueryState {
  return { status: 'ALL', page: 1, pageSize: 10 }
}

export function parseLearningQuery(query: LocationQuery): LearningListQueryState {
  const status = parseLearningStatusFilter(readFirstQueryValue(query.status))
  const paging = parsePageQuery({ page: query.page, pageSize: query.pageSize })
  return { status, ...paging }
}

export function buildLearningQuery(state: LearningListQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  if (state.status !== 'ALL') {
    query.status = state.status
  }
  return { ...query, ...buildPageQuery(state) }
}

/** 构造 `GET /api/v1/learning/courses` 参数（ALL 不传 status）。 */
export function buildLearningCoursesApiParams(
  state: LearningListQueryState
): LearningCourseListParams {
  const paging = parsePageQuery({ page: state.page, pageSize: state.pageSize })
  return {
    page: paging.page,
    pageSize: paging.pageSize,
    status: state.status === 'ALL' ? undefined : state.status
  }
}

/** 学习记录 Tab 查询状态（类型筛选 + 分页）。 */
export interface LearningRecordQueryState {
  recordType: LearningRecordType | ''
  page: number
  pageSize: number
}

export function createDefaultLearningRecordQuery(): LearningRecordQueryState {
  return { recordType: '', page: 1, pageSize: 10 }
}

export function parseLearningRecordQuery(query: LocationQuery): LearningRecordQueryState {
  const recordType = parseLearningRecordType(readFirstQueryValue(query.recordType)) ?? ''
  const paging = parsePageQuery({ page: query.page, pageSize: query.pageSize })
  return { recordType, ...paging }
}

/** 记录 Tab 的筛选/分页同样同步 URL（query 参数名 `recordPage`/`recordPageSize` 由调用方决定前缀）。 */
export function buildLearningRecordQuery(state: LearningRecordQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  if (state.recordType) {
    query.recordType = state.recordType
  }
  return { ...query, ...buildPageQuery(state) }
}

/** 构造 `GET /api/v1/learning/courses/{courseId}/records` 参数。 */
export function buildLearningRecordsApiParams(
  state: LearningRecordQueryState
): LearningRecordListParams {
  const paging = parsePageQuery({ page: state.page, pageSize: state.pageSize })
  return {
    page: paging.page,
    pageSize: paging.pageSize,
    recordType: state.recordType || undefined
  }
}
