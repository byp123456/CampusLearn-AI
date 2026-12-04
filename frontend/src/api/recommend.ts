import { ApiError, ErrorCodes } from './errors'
import { apiRequest, compactParams } from './http'

/**
 * M3 推荐模块 API（`Implements.md` v1.5 §7.1/§7.2，M3 T3.9 前端）。
 *
 * 契约要点（字段冻结，前端不自造）：
 * - `GET /recommendations`：`scene`（`HOME`/`COURSE_DETAIL`/`LEARNING`，必填）、
 *   `courseId`（详情页必填）、`limit`（默认 5，≤10）；响应 `data`：
 *   `{ items[], explainText?, explainAvailable, fallback }`，
 *   单项字段 `{ courseId, title, coverUrl, priceCent, reason, reasonType, score }`；
 * - `POST /recommendations/events`：`{ events[] }`，`event` 枚举 `EXPOSURE`/`CLICK`/`DETAIL_VIEW`，
 *   `eventId` 客户端生成且唯一（幂等去重），单批 ≤100；响应 `{ ack, accepted, duplicated }`；
 * - 推荐主响应不依赖 LLM：LLM 失败仅 `explainAvailable=false`、`fallback=true`，items 仍非空（REC-03）。
 *
 * 所有请求复用 `http.ts` 的 axios 实例（token 注入、401 处理、`ApiError` 归一）；
 * 埋点属旁路统计，调用方必须静默处理失败（D-M3-05：P0 接受少量丢失，不做 MQ）。
 */

/** §7.1 推荐场景枚举。 */
export const RECOMMEND_SCENES = ['HOME', 'COURSE_DETAIL', 'LEARNING'] as const
export type RecommendScene = (typeof RECOMMEND_SCENES)[number]

/** §7.1 推荐理由类型枚举（stable ordering 与契约一致）。 */
export const RECOMMEND_REASON_TYPES = [
  'RULE_TAG',
  'RULE_HOT',
  'SIMILAR_COURSE',
  'ITEM_CF',
  'LLM_EXPLAIN'
] as const
export type RecommendReasonType = (typeof RECOMMEND_REASON_TYPES)[number]

/** §7.2 埋点事件枚举。 */
export const RECOMMEND_EVENT_TYPES = ['EXPOSURE', 'CLICK', 'DETAIL_VIEW'] as const
export type RecommendEventType = (typeof RECOMMEND_EVENT_TYPES)[number]

/** §7.1 `limit` 默认值。 */
export const RECOMMEND_DEFAULT_LIMIT = 5
/** §7.1 `limit` 上限（后端同样收敛，前端提前收敛避免非法请求）。 */
export const RECOMMEND_LIMIT_MAX = 10
/** §7.2 单批事件上限。 */
export const RECOMMEND_EVENT_BATCH_MAX = 100

/** §7.1 推荐单项。 */
export interface RecommendationItem {
  courseId: number
  title: string
  coverUrl?: string | null
  /** 单位：分（前端只做展示换算，§0.1） */
  priceCent: number
  /** 可直接展示的推荐理由，如「与你关注的标签「Java」匹配」 */
  reason: string
  reasonType: RecommendReasonType
  /** 规则/融合分（0–1，后端口径） */
  score: number
}

/** §7.1 推荐列表响应 `data`。 */
export interface RecommendationResult {
  items: RecommendationItem[]
  /** LLM 生成的解释文案（`explainAvailable=false` 时可能为空） */
  explainText?: string | null
  /** LLM 解释是否可用；失败时为 false（推荐本身不为空） */
  explainAvailable: boolean
  /** 是否走了降级（LLM 超时/熔断/非法输出） */
  fallback: boolean
}

/** §7.1 请求 Query。 */
export interface RecommendationQuery {
  scene: RecommendScene
  /** 详情页必填；HOME/LEARNING 缺省 */
  courseId?: number
  /** 默认 5、上限 10（由 {@link normalizeRecommendLimit} 收敛） */
  limit?: number
}

/** §7.2 单条埋点事件。 */
export interface RecommendEvent {
  /** 客户端生成的唯一 ID（UUID v4），幂等键 */
  eventId: string
  courseId: number
  event: RecommendEventType
  scene: RecommendScene
  /** 1-based 曝光位置；点击事件建议携带 */
  position?: number
  /** 客户端时间（ISO-8601 带偏移；服务端 ±5min 容忍） */
  clientTs?: string
}

/** §7.2 上报请求体。 */
export interface RecommendEventsRequest {
  events: RecommendEvent[]
}

/** §7.2 上报响应 `data`。 */
export interface RecommendEventsResult {
  ack: boolean
  accepted: number
  duplicated: number
}

/**
 * 收敛 `limit`：缺省/非法值 → 默认 5，否则截断到 [1, 10]（§7.1）。
 *
 * 后端仍会二次校验；前端提前收敛避免把 `limit=0/50` 这类非法参数发出去。
 */
export function normalizeRecommendLimit(limit?: number): number {
  if (typeof limit !== 'number' || !Number.isFinite(limit)) {
    return RECOMMEND_DEFAULT_LIMIT
  }
  const truncated = Math.trunc(limit)
  if (truncated < 1) {
    return 1
  }
  return Math.min(truncated, RECOMMEND_LIMIT_MAX)
}

/**
 * 拉取推荐列表（`GET /recommendations`，REC-01~03，STUDENT+）。
 *
 * 未登录由调用方拦截（不请求，D-M3-07）；本函数只负责按契约发请求并解包。
 *
 * @throws {ApiError} 401/2001 未登录、1001 参数非法、网络异常（由 `http.ts` 归一）
 */
export function getRecommendations(query: RecommendationQuery): Promise<RecommendationResult> {
  return apiRequest<RecommendationResult>({
    url: '/recommendations',
    method: 'GET',
    params: compactParams({
      scene: query.scene,
      courseId: query.courseId,
      limit: normalizeRecommendLimit(query.limit)
    })
  })
}

/**
 * 上报推荐埋点（`POST /recommendations/events`，REC-04，STUDENT+）。
 *
 * - 空数组不发请求（直接返回空 ack），避免无意义往返；
 * - 单批 >100 属于调用方编程错误：直接抛 1001，由队列层负责切批；
 * - 失败（网络/限流/服务端异常）由调用方**静默**处理：埋点不阻塞页面（D-M3-05）。
 */
export function postRecommendEvents(events: readonly RecommendEvent[]): Promise<RecommendEventsResult> {
  if (events.length === 0) {
    return Promise.resolve({ ack: true, accepted: 0, duplicated: 0 })
  }
  if (events.length > RECOMMEND_EVENT_BATCH_MAX) {
    return Promise.reject(
      new ApiError({
        code: ErrorCodes.PARAM_INVALID,
        message: `单批埋点不能超过 ${RECOMMEND_EVENT_BATCH_MAX} 条`
      })
    )
  }
  return apiRequest<RecommendEventsResult>({
    url: '/recommendations/events',
    method: 'POST',
    data: { events: [...events] } satisfies RecommendEventsRequest
  })
}

/** 按契约单批上限切分事件（队列内部使用；顺序保持不变）。 */
export function chunkRecommendEvents(
  events: readonly RecommendEvent[],
  size: number = RECOMMEND_EVENT_BATCH_MAX
): RecommendEvent[][] {
  const batchSize = Number.isFinite(size) && size >= 1 ? Math.trunc(size) : RECOMMEND_EVENT_BATCH_MAX
  const batches: RecommendEvent[][] = []
  for (let index = 0; index < events.length; index += batchSize) {
    batches.push(events.slice(index, index + batchSize))
  }
  return batches
}
