import type { LearningProgressRequest } from '@/api/types'
import { createUuidV4 } from '@/utils/idempotency'

/**
 * 章节进度上报的纯逻辑（M1.7，`Implements.md` §19.5 / D-L-05）。
 *
 * 契约：服务端是幂等与写放大的最终裁决方（唯一索引 + 单调合并 + 30s 合并窗口 + 限流）；
 * 前端只做**体验层节流**：同一章节 30s 内重复上报不重复打接口，只提示「稍后再试」。
 */

/** 前端节流窗口（与服务端 `learning.progress.min-flush-seconds` 默认 30s 对齐）。 */
export const LEARNING_PROGRESS_MIN_INTERVAL_MS = 30_000
/** 百分比上限（0–100）。 */
export const LEARNING_PROGRESS_MAX_PERCENT = 100
/** 单次学习时长上限（秒，§19.5 durationSec ≤ 3600）。 */
export const LEARNING_DURATION_MAX_SEC = 3600
/** `eventId` 最大长度（§19.5）。 */
export const LEARNING_EVENT_ID_MAX_LENGTH = 64

/** 百分比收敛为 0–100 的整数（非法值回退 0）。 */
export function clampProgressPercent(value: unknown): number {
  const parsed = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(parsed)) {
    return 0
  }
  return Math.min(LEARNING_PROGRESS_MAX_PERCENT, Math.max(0, Math.round(parsed)))
}

/** 学习时长收敛为 0–3600 的整数（非法值回退 0）。 */
export function clampDurationSec(value: unknown): number {
  const parsed = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(parsed)) {
    return 0
  }
  return Math.min(LEARNING_DURATION_MAX_SEC, Math.max(0, Math.round(parsed)))
}

/** 播放/阅读位置收敛为 ≥0 的整数（非法值回退 0）。 */
export function clampPositionSec(value: unknown): number {
  const parsed = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(parsed)) {
    return 0
  }
  return Math.max(0, Math.round(parsed))
}

/** 学习记录去重键：UUID v4（≤64 字符，满足 `eventId` 约束）。 */
export function createLearningEventId(): string {
  return createUuidV4()
}

/** 客户端时间戳（ISO-8601，仅诊断/记录用；服务端以接收时间为准）。 */
export function createClientTs(now: Date = new Date()): string {
  return now.toISOString()
}

export interface ProgressPayloadInput {
  progressPercent: number
  durationSec?: number
  positionSec?: number
  /** 不传则自动生成 UUID；传入时按 64 字符截断 */
  eventId?: string
  clientTs?: string
  now?: Date
}

/**
 * 构造 §19.5 请求体：字段做前端侧收敛，避免把显然越界的值发给服务端。
 *
 * 注意：`progressPercent` 仍是必填，服务端只取 `max(旧, 新)`，前端不判断「是否倒退」。
 */
export function buildProgressPayload(input: ProgressPayloadInput): LearningProgressRequest {
  const payload: LearningProgressRequest = {
    progressPercent: clampProgressPercent(input.progressPercent)
  }
  if (input.positionSec !== undefined) {
    payload.positionSec = clampPositionSec(input.positionSec)
  }
  if (input.durationSec !== undefined) {
    payload.durationSec = clampDurationSec(input.durationSec)
  }
  const eventId = (input.eventId ?? createLearningEventId()).slice(0, LEARNING_EVENT_ID_MAX_LENGTH)
  payload.eventId = eventId || createLearningEventId()
  payload.clientTs = input.clientTs ?? createClientTs(input.now)
  return payload
}

/**
 * 同一章节的上报节流器（30s 窗口）。
 *
 * 只影响体验层：窗口内不重复发请求，提示用户稍后再试；真正保证幂等的是服务端合并。
 */
export class ProgressReportThrottle {
  private readonly lastReportAt = new Map<number, number>()

  constructor(private readonly windowMs: number = LEARNING_PROGRESS_MIN_INTERVAL_MS) {}

  /** 距可再次上报还需等待的毫秒数；0 表示可以立即上报。 */
  remainingMs(chapterId: number, now: number = Date.now()): number {
    const last = this.lastReportAt.get(chapterId)
    if (last === undefined) {
      return 0
    }
    const elapsed = now - last
    if (elapsed >= this.windowMs) {
      return 0
    }
    return this.windowMs - Math.max(0, elapsed)
  }

  /** 是否允许发请求。 */
  canReport(chapterId: number, now: number = Date.now()): boolean {
    return this.remainingMs(chapterId, now) === 0
  }

  /** 记录一次成功发起的上报时间。 */
  markReported(chapterId: number, now: number = Date.now()): void {
    this.lastReportAt.set(chapterId, now)
  }

  /** 清空节流状态（切换课程/重新加载时调用）。 */
  reset(): void {
    this.lastReportAt.clear()
  }
}

interface ChapterLike {
  chapterId: number
  status: string
}

/**
 * 选择默认学习的章节：优先服务端记录的上次章节 → 第一个未完成章节 → 第一章。
 *
 * 返回 `null` 表示课程暂无章节（详情页需展示空态）。
 */
export function pickChapterForLearning(
  chapters: readonly ChapterLike[],
  preferredChapterId?: number | null
): number | null {
  if (chapters.length === 0) {
    return null
  }
  if (
    typeof preferredChapterId === 'number' &&
    chapters.some((chapter) => chapter.chapterId === preferredChapterId)
  ) {
    return preferredChapterId
  }
  const firstUnfinished = chapters.find((chapter) => chapter.status !== 'COMPLETED')
  return firstUnfinished?.chapterId ?? chapters[0].chapterId
}

/** 节流提示文案：`剩余 23 秒`。 */
export function throttleHintMessage(remainingMs: number): string {
  const seconds = Math.max(1, Math.ceil(remainingMs / 1000))
  return `同一章节 ${seconds} 秒内已上报过，请稍后再试（服务端会合并重复进度）`
}

/** 学习时长展示（秒 → `x 分 y 秒` / `x 分钟` / `x 秒`）。 */
export function formatStudyDuration(totalSeconds: number | null | undefined): string {
  const parsed = typeof totalSeconds === 'number' ? totalSeconds : Number(totalSeconds)
  const seconds = Number.isFinite(parsed) ? Math.max(0, Math.round(parsed)) : 0
  if (seconds < 60) {
    return `${seconds} 秒`
  }
  const minutes = Math.floor(seconds / 60)
  const rest = seconds % 60
  if (rest === 0) {
    return `${minutes} 分钟`
  }
  return `${minutes} 分 ${rest} 秒`
}
