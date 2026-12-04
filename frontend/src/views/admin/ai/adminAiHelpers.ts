import type {
  FaqCreateBody,
  FaqItem,
  FaqUpdateBody,
  FallbackType,
  LowConfidenceListParams,
  QualityGranularity,
  QualityMetrics,
  QualityMetricsParams
} from '@/api/adminAi'
import { FAQ_ANSWER_MAX, FAQ_QUESTION_MAX, FALLBACK_TYPES } from '@/api/adminAi'
import { isIsoDateTime, positiveIntOrUndefined } from '../adminQuery'

/** 长度上限（页面表单与校验共用，来源契约 §9.3）。 */
export { FAQ_ANSWER_MAX, FAQ_QUESTION_MAX }

/**
 * M3 管理端 AI 运营页支撑逻辑（T3.10）：查询状态 ↔ 契约 Query、指标口径文案、
 * 低置信记录展示格式化、FAQ 表单校验与请求体组装。
 *
 * 与 `views/admin/adminQuery.ts` / `adminRules.ts` 同一思路：把可机械测试的分支
 * 从 `.vue` 中抽出来，页面只负责渲染与交互。契约来源：`Implements.md` v1.5 §9.1–§9.4、
 * `docs/spec/M3-recommend.md` §7.4/§8。
 */

// ---------------------------------------------------------------------------
// 质量台：指标口径（Spec §8「诚实口径」）
// ---------------------------------------------------------------------------

/** 指标默认统计窗口（天）：M3 P0 只展示近期近似指标，不做历史 BI。 */
export const METRICS_DEFAULT_DAYS = 7

/** 统一口径提示（页面固定展示，不依赖后端是否返回 `note`）。 */
export const QUALITY_METRICS_CALIBER_TEXT =
  '本页指标为 M3 P0「近似口径」，不伪造准确 BI：chatTotal 来自 Micrometer 计数器（自进程启动累计，非历史区间）；' +
  'fallbackCount 仅统计低置信落库的 query（非全部兜底场景）；noCitationCount 恒为 0（M2 已强制「无引用即兜底」）；' +
  'dashscopeFailureCount/circuitOpenCount/p95LatencyMs 来自 Resilience4j/Micrometer 采样，受重启与采样影响，非严格区间分位。'

/** 六个指标卡的展示定义（顺序与契约 §9.2 一致）。 */
export type QualityMetricKey =
  | 'chatTotal'
  | 'fallbackCount'
  | 'noCitationCount'
  | 'dashscopeFailureCount'
  | 'circuitOpenCount'
  | 'p95LatencyMs'

/** 单指标卡：展示值 + 该指标的口径提示（配合 el-tooltip）。 */
export interface QualityMetricCard {
  key: QualityMetricKey
  label: string
  value: string
  unit?: string
  hint: string
}

const METRIC_CARD_DEFS: ReadonlyArray<{
  key: QualityMetricKey
  label: string
  unit?: string
  hint: string
}> = [
  {
    key: 'chatTotal',
    label: '答疑总次数',
    hint: 'Micrometer ai_chat_* 计数器，自进程启动累计，不是历史区间精确值（重启归零）。'
  },
  {
    key: 'fallbackCount',
    label: '兜底次数',
    hint: '仅统计低置信/兜底落库的 query（low_confidence_queries 区间计数），不含未落库的兜底场景。'
  },
  {
    key: 'noCitationCount',
    label: '无引用回答',
    hint: '恒为 0：M2 已强制「无引用即兜底」，不存在未引用回答被记录。'
  },
  {
    key: 'dashscopeFailureCount',
    label: 'DashScope 失败',
    hint: '来自 Resilience4j/Micrometer 失败计数，受采样与进程重启影响，为近似值。'
  },
  {
    key: 'circuitOpenCount',
    label: '熔断打开次数',
    hint: '当前熔断状态采样的打开次数，非历史区间累计（近似口径）。'
  },
  {
    key: 'p95LatencyMs',
    label: '答疑 P95 时延',
    unit: 'ms',
    hint: 'Micrometer timer 自启动累计分位，非严格区间 P95，仅用于趋势感知。'
  }
]

/** 数值展示：非法/缺省 → `—`（不伪造 0）。 */
export function formatMetricNumber(value: number | null | undefined): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return '—'
  }
  return String(Math.trunc(value))
}

/** 相似度展示：0–1 保留 4 位小数（契约 §11.9.1）；非法 → `—`。 */
export function formatSimilarity(value: number | null | undefined): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return '—'
  }
  return value.toFixed(4)
}

/**
 * 组装六个指标卡；`metrics=null`（未加载/加载失败）时展示 `—`，
 * 口径提示始终展示，避免“0 值”被误解为真实数据。
 */
export function metricCardsFor(metrics: QualityMetrics | null): QualityMetricCard[] {
  return METRIC_CARD_DEFS.map((def) => {
    const raw = metrics ? metrics[def.key] : undefined
    return {
      key: def.key,
      label: def.label,
      value: formatMetricNumber(raw),
      unit: def.unit,
      hint: def.hint
    }
  })
}

// ---------------------------------------------------------------------------
// 质量台：查询状态
// ---------------------------------------------------------------------------

/** 低置信列表筛选状态（`courseId` 保留文本用于回显，提交时转正整数）。 */
export interface QualityQueryState {
  courseId: string
  /** ISO-8601（含时区偏移） */
  from: string
  /** ISO-8601（含时区偏移） */
  to: string
  fallbackType: FallbackType | ''
  page: number
  pageSize: number
}

export function createDefaultQualityQuery(): QualityQueryState {
  return { courseId: '', from: '', to: '', fallbackType: '', page: 1, pageSize: 10 }
}

/** 筛选前置校验：返回阻断原因（空数组表示可提交）。 */
export function qualityQueryIssues(state: QualityQueryState): string[] {
  const issues: string[] = []
  if (state.courseId.trim() && positiveIntOrUndefined(state.courseId) === undefined) {
    issues.push('课程 ID 需为正整数（留空表示全部课程）')
  }
  if (state.from.trim() && !isIsoDateTime(state.from)) {
    issues.push('开始时间需为 ISO-8601（含时区偏移），如 2026-12-01T00:00:00+08:00')
  }
  if (state.to.trim() && !isIsoDateTime(state.to)) {
    issues.push('结束时间需为 ISO-8601（含时区偏移），如 2026-12-04T23:59:59+08:00')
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

/** 组装 §9.1 低置信列表 Query（空值不提交）。 */
export function buildLowConfidenceParams(state: QualityQueryState): LowConfidenceListParams {
  return {
    page: state.page,
    pageSize: state.pageSize,
    from: state.from.trim() || undefined,
    to: state.to.trim() || undefined,
    courseId: positiveIntOrUndefined(state.courseId),
    fallbackType: state.fallbackType || undefined
  }
}

// ---------------------------------------------------------------------------
// 质量台：指标区间
// ---------------------------------------------------------------------------

export interface MetricsRangeState {
  from: string
  to: string
  granularity: QualityGranularity
}

function pad2(value: number): string {
  return String(value).padStart(2, '0')
}

/**
 * `Date` → 本地时区 ISO-8601（含偏移），如 `2026-12-04T20:41:00+08:00`。
 *
 * 与 `adminQuery.isIsoDateTime`（要求带偏移）配套；不用 `toISOString()` 是为了
 * 让运营看到的区间与本地时区一致，便于和后端日志对时。
 */
export function toIsoWithOffset(date: Date): string {
  const offsetMinutes = -date.getTimezoneOffset()
  const sign = offsetMinutes >= 0 ? '+' : '-'
  const abs = Math.abs(offsetMinutes)
  const offset = `${sign}${pad2(Math.floor(abs / 60))}:${pad2(abs % 60)}`
  return (
    `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}` +
    `T${pad2(date.getHours())}:${pad2(date.getMinutes())}:${pad2(date.getSeconds())}${offset}`
  )
}

/** 默认指标窗口：近 7 天（`from` = now-7d，`to` = now）。 */
export function defaultMetricsRange(now: Date = new Date()): MetricsRangeState {
  const from = new Date(now.getTime() - METRICS_DEFAULT_DAYS * 24 * 60 * 60 * 1000)
  return { from: toIsoWithOffset(from), to: toIsoWithOffset(now), granularity: 'day' }
}

/** 指标区间校验（from/to 为契约必填，granularity 默认 day）。 */
export function metricsRangeIssues(range: Pick<MetricsRangeState, 'from' | 'to'>): string[] {
  const issues: string[] = []
  if (!range.from.trim()) {
    issues.push('请填写指标统计开始时间')
  } else if (!isIsoDateTime(range.from)) {
    issues.push('指标开始时间需为 ISO-8601（含时区偏移）')
  }
  if (!range.to.trim()) {
    issues.push('请填写指标统计结束时间')
  } else if (!isIsoDateTime(range.to)) {
    issues.push('指标结束时间需为 ISO-8601（含时区偏移）')
  }
  if (
    range.from.trim() &&
    range.to.trim() &&
    isIsoDateTime(range.from) &&
    isIsoDateTime(range.to) &&
    Date.parse(range.from) > Date.parse(range.to)
  ) {
    issues.push('指标开始时间不能晚于结束时间')
  }
  return issues
}

/** 组装 §9.2 指标 Query。 */
export function buildMetricsParams(range: MetricsRangeState): QualityMetricsParams {
  return {
    from: range.from.trim(),
    to: range.to.trim(),
    granularity: range.granularity || 'day'
  }
}

// ---------------------------------------------------------------------------
// 兜底类型展示
// ---------------------------------------------------------------------------

const FALLBACK_TYPE_META: Readonly<
  Record<FallbackType, { label: string; tagType: 'success' | 'warning' | 'danger' | 'info' | 'primary' }>
> = {
  NONE: { label: '未兜底', tagType: 'info' },
  FAQ: { label: 'FAQ 兜底', tagType: 'success' },
  OLLAMA: { label: 'Ollama 兜底', tagType: 'warning' },
  HOT_COURSE: { label: '热门课程兜底', tagType: 'primary' },
  AI_BUSY: { label: 'AI 繁忙兜底', tagType: 'danger' }
}

/** 兜底类型下拉项（顺序与契约枚举一致）。 */
export const FALLBACK_TYPE_OPTIONS: ReadonlyArray<{ value: FallbackType; label: string }> =
  FALLBACK_TYPES.map((value) => ({ value, label: FALLBACK_TYPE_META[value].label }))

/** 兜底类型中文标签；未知值原样返回（只读兼容后端新增枚举）。 */
export function fallbackTypeLabel(type: string | null | undefined): string {
  if (!type) {
    return '—'
  }
  return FALLBACK_TYPE_META[type as FallbackType]?.label ?? type
}

/** 兜底类型标签颜色；未知值用 info。 */
export function fallbackTypeTagType(
  type: string | null | undefined
): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (!type) {
    return 'info'
  }
  return FALLBACK_TYPE_META[type as FallbackType]?.tagType ?? 'info'
}

// ---------------------------------------------------------------------------
// FAQ 表单（§9.3/§9.4）
// ---------------------------------------------------------------------------

export interface FaqFormState {
  question: string
  answer: string
  /** 文本保留原样；空 = 全局 FAQ */
  courseId: string
  enabled: boolean
}

export function createFaqForm(): FaqFormState {
  return { question: '', answer: '', courseId: '', enabled: true }
}

/** 由列表项回填编辑表单。 */
export function faqFormFromItem(item: FaqItem): FaqFormState {
  return {
    question: item.question,
    answer: item.answer,
    courseId: item.courseId === null || item.courseId === undefined ? '' : String(item.courseId),
    enabled: item.enabled
  }
}

/** FAQ 表单校验：返回阻断原因（空数组表示可提交）。 */
export function faqFormIssues(form: FaqFormState): string[] {
  const issues: string[] = []
  const question = form.question.trim()
  const answer = form.answer.trim()
  if (!question) {
    issues.push('请填写问题（question）')
  } else if (question.length > FAQ_QUESTION_MAX) {
    issues.push(`问题不能超过 ${FAQ_QUESTION_MAX} 字`)
  }
  if (!answer) {
    issues.push('请填写回答（answer，人工撰写）')
  } else if (answer.length > FAQ_ANSWER_MAX) {
    issues.push(`回答不能超过 ${FAQ_ANSWER_MAX} 字`)
  }
  if (form.courseId.trim() && positiveIntOrUndefined(form.courseId) === undefined) {
    issues.push('课程 ID 需为正整数（留空表示全局 FAQ）')
  }
  return issues
}

/** 组装新增 FAQ 请求体（question/answer 去除首尾空白；全局 FAQ 不带 courseId）。 */
export function buildFaqCreateBody(form: FaqFormState): FaqCreateBody {
  return {
    question: form.question.trim(),
    answer: form.answer.trim(),
    courseId: positiveIntOrUndefined(form.courseId),
    enabled: form.enabled
  }
}

/** 组装更新 FAQ 请求体（§9.4 全量覆盖，enabled 显式发送）。 */
export function buildFaqUpdateBody(form: FaqFormState): FaqUpdateBody {
  return {
    question: form.question.trim(),
    answer: form.answer.trim(),
    courseId: positiveIntOrUndefined(form.courseId),
    enabled: form.enabled
  }
}
