import type { PageResult } from './types'
import { apiRequest, compactParams } from './http'

/**
 * M3 管理端 AI 运营 API（`Implements.md` v1.5 §9.1–§9.4，M3 T3.10 前端）。
 *
 * 契约要点（字段冻结，前端不自造）：
 * - `GET /admin/ai/quality/low-confidence`：Query `page/pageSize/from/to/courseId/marked`；
 *   `data` 为分页低置信记录（`id/traceId/userId/courseId/queryPreview/topSimilarity/fallbackType/createdAt`），
 *   `queryPreview` 只返回脱敏截断值（≤200），`userId` 内部使用不在页面直接展示；
 * - `GET /admin/ai/quality/metrics`：Query `from/to/granularity`（`hour`/`day`）；
 *   `data` 为 `chatTotal/fallbackCount/noCitationCount/dashscopeFailureCount/circuitOpenCount/p95LatencyMs`，
 *   可能附 `note`（口径说明）。**指标为 P0 近似口径**（Spec §8）：`chatTotal` 为自启动累计、
 *   `noCitationCount` 恒 0、`p95LatencyMs` 非严格区间分位，前端必须展示口径提示；
 * - FAQ（M2 已实现，§9.3/§9.4）：`POST` 返回 201 `{faqId}`；`GET` 分页；`PUT/DELETE` 按 `faqId`；
 *   字段 `question`（≤500）/`answer`（≤2000）/`courseId`（null=全局）/`enabled`。
 *
 * 所有请求复用 `http.ts` 的 axios 实例（token 注入、401 处理、`ApiError` 归一）；
 * 权限由路由守卫做体验层限制，最终以服务端 403（OPERATOR/ADMIN）为准。
 */

// ---------------------------------------------------------------------------
// 质量台：枚举 / 类型
// ---------------------------------------------------------------------------

/** §6.1 兜底类型枚举（低置信记录 `fallbackType`，与 AI 答疑响应一致）。 */
export const FALLBACK_TYPES = ['NONE', 'FAQ', 'OLLAMA', 'HOT_COURSE', 'AI_BUSY'] as const
export type FallbackType = (typeof FALLBACK_TYPES)[number]

/** §9.2 指标聚合粒度。 */
export const QUALITY_GRANULARITIES = ['hour', 'day'] as const
export type QualityGranularity = (typeof QUALITY_GRANULARITIES)[number]

/** §9.1 低置信列表 Query。 */
export interface LowConfidenceListParams {
  page: number
  pageSize: number
  /** ISO-8601（含时区偏移），如 `2026-12-01T00:00:00+08:00` */
  from?: string
  /** ISO-8601（含时区偏移） */
  to?: string
  courseId?: number
  /**
   * 兜底类型过滤（§11.9.1 内部查询字段，§9.1 公网透传）。
   *
   * 低置信列表页按 `fallbackType` 筛选可定位「FAQ 兜底 / AI 繁忙」等场景；
   * 枚举与 `Implements.md` §6.1 一致。
   */
  fallbackType?: FallbackType
  /** 人工标记过滤（§9.1 预留字段；当前后端未落库时忽略） */
  marked?: boolean
}

/**
 * §11.9.1 低置信记录。
 *
 * `queryHash` 后端内部字段（可选透传）；`userId` 内部使用，页面不展示。
 */
export interface LowConfidenceRecord {
  id: number
  traceId: string
  userId?: number
  courseId?: number | null
  queryHash?: string
  /** 脱敏/截断 ≤200 */
  queryPreview: string
  /** 0–1，保留 4 位小数 */
  topSimilarity: number
  fallbackType: FallbackType
  createdAt: string
}

/**
 * §9.1 低置信分页响应。
 *
 * 契约 §11.9.1 含 `totalPages`，但 M3 后端最小实现只保证 `records/page/pageSize/total`；
 * 这里将 `totalPages` 声明为可选，页面按 `total/pageSize` 兜底计算，避免依赖未返回字段。
 */
export interface LowConfidencePage {
  records: LowConfidenceRecord[]
  page: number
  pageSize: number
  total: number
  totalPages?: number
}

/** §9.2 指标 Query。 */
export interface QualityMetricsParams {
  /** ISO-8601（含时区偏移） */
  from: string
  /** ISO-8601（含时区偏移） */
  to: string
  granularity?: QualityGranularity
}

/**
 * §9.2 降级/熔断指标（P0 近似口径，见 Spec §8）。
 *
 * 字段非空；`note` 为后端可选口径说明（前端不依赖，统一口径文案由页面固定展示）。
 */
export interface QualityMetrics {
  chatTotal: number
  fallbackCount: number
  noCitationCount: number
  dashscopeFailureCount: number
  circuitOpenCount: number
  p95LatencyMs: number
  note?: string | null
}

// ---------------------------------------------------------------------------
// FAQ 运营：类型
// ---------------------------------------------------------------------------

/** §9.3 `question` 长度上限。 */
export const FAQ_QUESTION_MAX = 500
/** §9.3 `answer` 长度上限。 */
export const FAQ_ANSWER_MAX = 2000

/** §9.4 FAQ 列表项（`FaqVO`）。 */
export interface FaqItem {
  faqId: number
  question: string
  answer: string
  /** `null` = 全局 FAQ */
  courseId?: number | null
  enabled: boolean
  createdAt: string
  updatedAt: string
}

/** §9.4 FAQ 分页 Query。 */
export interface FaqListParams {
  courseId?: number
  page: number
  pageSize: number
}

/** §9.3 新增 FAQ 请求体。 */
export interface FaqCreateBody {
  /** ≤500 */
  question: string
  /** ≤2000 */
  answer: string
  /** 可空=全局 FAQ */
  courseId?: number | null
  /** 可选，默认 true（创建后即时生效） */
  enabled?: boolean
}

/** §9.4 更新 FAQ 请求体（全量覆盖；`enabled` 缺省 true）。 */
export interface FaqUpdateBody {
  /** ≤500 */
  question: string
  /** ≤2000 */
  answer: string
  /** 可空=全局 FAQ */
  courseId?: number | null
  enabled: boolean
}

/** §9.3 新增响应（HTTP 201）：`{faqId}`。 */
export interface FaqCreatedResult {
  faqId: number
}

/** §9.4 更新响应：`{faqId, updatedAt}`。 */
export interface FaqUpdatedResult {
  faqId: number
  updatedAt?: string | null
}

/** §9.4 删除响应：`{faqId, deleted}`。 */
export interface FaqDeletedResult {
  faqId: number
  deleted: boolean
}

// ---------------------------------------------------------------------------
// 质量台 API（§9.1 / §9.2，OPERATOR/ADMIN）
// ---------------------------------------------------------------------------

/**
 * 低置信 query 列表（`GET /admin/ai/quality/low-confidence`，§9.1）。
 *
 * @throws {ApiError} 1001/1002 参数/分页非法、2002 无权限、网络异常
 */
export function listLowConfidence(params: LowConfidenceListParams): Promise<LowConfidencePage> {
  return apiRequest<LowConfidencePage>({
    url: '/admin/ai/quality/low-confidence',
    method: 'GET',
    params: compactParams({
      page: params.page,
      pageSize: params.pageSize,
      from: params.from,
      to: params.to,
      courseId: params.courseId,
      fallbackType: params.fallbackType,
      marked: params.marked
    })
  })
}

/**
 * 降级/熔断指标（`GET /admin/ai/quality/metrics`，§9.2）。
 *
 * @throws {ApiError} 1001/2002/7002 等（按 `http.ts` 归一）
 */
export function getQualityMetrics(params: QualityMetricsParams): Promise<QualityMetrics> {
  return apiRequest<QualityMetrics>({
    url: '/admin/ai/quality/metrics',
    method: 'GET',
    params: compactParams({
      from: params.from,
      to: params.to,
      granularity: params.granularity
    })
  })
}

// ---------------------------------------------------------------------------
// FAQ 运营 API（§9.3 / §9.4，OPERATOR/ADMIN）
// ---------------------------------------------------------------------------

/** FAQ 分页查询（`GET /admin/ai/faq?courseId=&page=&pageSize=`，§9.4）。 */
export function listFaq(params: FaqListParams): Promise<PageResult<FaqItem>> {
  return apiRequest<PageResult<FaqItem>>({
    url: '/admin/ai/faq',
    method: 'GET',
    params: compactParams({
      courseId: params.courseId,
      page: params.page,
      pageSize: params.pageSize
    })
  })
}

/**
 * 新增 FAQ（`POST /admin/ai/faq`，§9.3）：成功 HTTP 201，`data` 为 `{faqId}`。
 *
 * FAQ 存 ai-service PG，变更即时生效（低置信兜底读取同一数据源）。
 */
export function createFaq(body: FaqCreateBody): Promise<FaqCreatedResult> {
  return apiRequest<FaqCreatedResult>({
    url: '/admin/ai/faq',
    method: 'POST',
    data: {
      question: body.question,
      answer: body.answer,
      courseId: body.courseId ?? undefined,
      enabled: body.enabled
    }
  })
}

/** 更新 FAQ（`PUT /admin/ai/faq/{faqId}`，§9.4，全量覆盖）。 */
export function updateFaq(faqId: number, body: FaqUpdateBody): Promise<FaqUpdatedResult> {
  return apiRequest<FaqUpdatedResult>({
    url: `/admin/ai/faq/${faqId}`,
    method: 'PUT',
    data: {
      question: body.question,
      answer: body.answer,
      courseId: body.courseId ?? undefined,
      enabled: body.enabled
    }
  })
}

/** 删除 FAQ（`DELETE /admin/ai/faq/{faqId}`，§9.4，物理删除；不存在 → 3001）。 */
export function deleteFaq(faqId: number): Promise<FaqDeletedResult> {
  return apiRequest<FaqDeletedResult>({
    url: `/admin/ai/faq/${faqId}`,
    method: 'DELETE'
  })
}
