import type {
  LearningRecordType,
  LearningStatus,
  LearningStatusFilter
} from '@/api/types'
import { LEARNING_STATUSES, LEARNING_STATUS_FILTERS } from '@/api/types'

/**
 * 学习模块展示配置（M1.7，`Implements.md` §19 / §17.3 枚举只加值）。
 *
 * 枚举严格来自契约，不在前端自造状态；未知值一律兜底为中性展示，避免白屏。
 */

export type LearningTagType = 'success' | 'info' | 'warning' | 'danger'

export interface LearningStatusMeta {
  label: string
  tagType: LearningTagType
  /** 一句话说明（详情页/提示用） */
  hint: string
}

/** §7.1 学习状态机：NOT_STARTED → IN_PROGRESS → COMPLETED（只前进）。 */
export const LEARNING_STATUS_META: Readonly<Record<LearningStatus, LearningStatusMeta>> = {
  NOT_STARTED: {
    label: '未开始',
    tagType: 'info',
    hint: '尚未产生学习进度，选择章节开始学习吧'
  },
  IN_PROGRESS: {
    label: '学习中',
    tagType: 'warning',
    hint: '学习进度只前进不后退，可随时继续'
  },
  COMPLETED: {
    label: '已完成',
    tagType: 'success',
    hint: '完成状态由服务端推导，完成后不可回退'
  }
}

/** 状态筛选下拉项：`ALL` 置前（默认）。 */
export const LEARNING_STATUS_FILTER_OPTIONS: ReadonlyArray<{
  value: LearningStatusFilter
  label: string
}> = [
  { value: 'ALL', label: '全部状态' },
  ...LEARNING_STATUSES.map((status) => ({
    value: status,
    label: LEARNING_STATUS_META[status].label
  }))
]

/** 枚举校验：URL/接口字符串是否为合法学习状态。 */
export function parseLearningStatus(value: unknown): LearningStatus | null {
  if (typeof value !== 'string') {
    return null
  }
  const normalized = value.trim().toUpperCase()
  return (LEARNING_STATUSES as readonly string[]).includes(normalized)
    ? (normalized as LearningStatus)
    : null
}

/** 状态元信息（未知状态兜底）。 */
export function learningStatusMeta(status: string | null | undefined): LearningStatusMeta {
  const parsed = parseLearningStatus(status)
  return parsed
    ? LEARNING_STATUS_META[parsed]
    : { label: status ? String(status) : '未知', tagType: 'info', hint: '' }
}

/** 状态筛选解析：非法/缺省 → `ALL`（列表语义为「不筛选」）。 */
export function parseLearningStatusFilter(value: unknown): LearningStatusFilter {
  if (typeof value !== 'string') {
    return 'ALL'
  }
  const normalized = value.trim().toUpperCase()
  return (LEARNING_STATUS_FILTERS as readonly string[]).includes(normalized)
    ? (normalized as LearningStatusFilter)
    : 'ALL'
}

/** 状态筛选展示文案。 */
export function learningStatusFilterLabel(filter: LearningStatusFilter): string {
  return filter === 'ALL' ? '全部状态' : LEARNING_STATUS_META[filter].label
}

/** §19.6 学习记录类型展示。 */
export const LEARNING_RECORD_TYPE_META: Readonly<
  Record<LearningRecordType, { label: string; tagType: LearningTagType }>
> = {
  START: { label: '开始学习', tagType: 'info' },
  PROGRESS: { label: '进度推进', tagType: 'warning' },
  COMPLETE: { label: '章节完成', tagType: 'success' }
}

export const LEARNING_RECORD_TYPE_OPTIONS: ReadonlyArray<{
  value: LearningRecordType
  label: string
}> = (Object.keys(LEARNING_RECORD_TYPE_META) as LearningRecordType[]).map((type) => ({
  value: type,
  label: LEARNING_RECORD_TYPE_META[type].label
}))

/** 枚举校验：学习记录类型。 */
export function parseLearningRecordType(value: unknown): LearningRecordType | null {
  if (typeof value !== 'string') {
    return null
  }
  const normalized = value.trim().toUpperCase()
  return (Object.keys(LEARNING_RECORD_TYPE_META) as string[]).includes(normalized)
    ? (normalized as LearningRecordType)
    : null
}

/** `recordType` 元信息（未知值兜底）。 */
export function learningRecordTypeMeta(
  type: string | null | undefined
): { label: string; tagType: LearningTagType } {
  const parsed = parseLearningRecordType(type)
  return parsed
    ? LEARNING_RECORD_TYPE_META[parsed]
    : { label: type ? String(type) : '未知', tagType: 'info' }
}
