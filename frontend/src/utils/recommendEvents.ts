import {
  RECOMMEND_EVENT_BATCH_MAX,
  postRecommendEvents,
  type RecommendEvent,
  type RecommendEventType,
  type RecommendScene
} from '@/api/recommend'
import { createUuidV4 } from './idempotency'

/**
 * M3 T3.9 推荐埋点队列（REC-04 前端侧）。
 *
 * 目标：曝光/点击上报不阻塞页面、不因网络问题影响体验（D-M3-05：P0 接受少量丢失）。
 *
 * 约束实现：
 * - `eventId` 由客户端 UUID v4 生成（后端按 `eventId` 唯一索引幂等去重）；
 * - `clientTs` 用 `Date#toISOString()`（ISO-8601 带 `Z` 偏移，后端 ±5min 容忍，§7.2）；
 * - 单批 ≤100（{@link RECOMMEND_EVENT_BATCH_MAX}），超出自动切批；
 * - **同一时刻只有一个 batch 在途**：前次未完成时新事件进入内存队列，发送完成后续发；
 * - 失败静默丢弃当前批（埋点是旁路统计），不影响后续批次；
 * - 组件卸载 `dispose()` 后不再接收新事件（已排队批次仍尽力发出）。
 */

/** 未生成 `eventId/clientTs` 前的业务事件草稿。 */
export interface RecommendEventDraft {
  courseId: number
  event: RecommendEventType
  scene: RecommendScene
  position?: number
}

export interface RecommendEventQueueOptions {
  /** 发送实现（默认走 `postRecommendEvents`；单测注入假实现）。 */
  post?: (events: RecommendEvent[]) => Promise<unknown>
  /** 时钟（默认 `new Date()`；单测注入固定时间）。 */
  now?: () => Date
  /** 事件 ID 生成器（默认 UUID v4；单测可注入自增序列）。 */
  generateEventId?: () => string
}

function isValidCourseId(value: number): boolean {
  return Number.isFinite(value) && Number.isInteger(value) && value > 0
}

export class RecommendEventQueue {
  private readonly post: (events: RecommendEvent[]) => Promise<unknown>
  private readonly now: () => Date
  private readonly generateEventId: () => string

  private readonly pending: RecommendEvent[] = []
  private tail: Promise<void> = Promise.resolve()
  private scheduled = false
  private disposed = false

  constructor(options: RecommendEventQueueOptions = {}) {
    this.post = options.post ?? ((events) => postRecommendEvents(events))
    this.now = options.now ?? (() => new Date())
    this.generateEventId = options.generateEventId ?? createUuidV4
  }

  /** 当前尚未发送的事件数（诊断/单测）。 */
  get size(): number {
    return this.pending.length
  }

  /**
   * 上报曝光：按数组顺序 1-based position；重复 courseId 只记一次。
   *
   * 调用方负责过滤「当前课程」等不应展示的项；本方法只做防御性去重。
   */
  reportExposures(scene: RecommendScene, courseIds: readonly number[]): void {
    const seen = new Set<number>()
    let position = 0
    for (const courseId of courseIds) {
      if (!isValidCourseId(courseId) || seen.has(courseId)) {
        continue
      }
      seen.add(courseId)
      position += 1
      this.enqueue({ courseId, event: 'EXPOSURE', scene, position })
    }
  }

  /** 上报点击：position 为卡片在推荐列表中的 1-based 位置。 */
  reportClick(scene: RecommendScene, courseId: number, position: number): void {
    if (!isValidCourseId(courseId)) {
      return
    }
    this.enqueue({ courseId, event: 'CLICK', scene, position })
  }

  /** 等待队列排空（测试与卸载前使用；页面正常路径 fire-and-forget）。 */
  async waitForIdle(): Promise<void> {
    for (;;) {
      const current = this.tail
      await current
      if (current === this.tail) {
        return
      }
    }
  }

  /** 组件卸载：后续事件不再入队；已排队批次仍会尝试发送。 */
  dispose(): void {
    this.disposed = true
  }

  private enqueue(draft: RecommendEventDraft): void {
    if (this.disposed) {
      return
    }
    this.pending.push({
      eventId: this.generateEventId(),
      courseId: draft.courseId,
      event: draft.event,
      scene: draft.scene,
      position: draft.position,
      clientTs: this.now().toISOString()
    })
    this.schedule()
  }

  /** 串行发送：保证同一时刻只有一个 batch 在途。 */
  private schedule(): void {
    if (this.scheduled) {
      return
    }
    this.scheduled = true
    this.tail = this.tail.then(async () => {
      this.scheduled = false
      while (this.pending.length > 0) {
        const batch = this.pending.splice(0, RECOMMEND_EVENT_BATCH_MAX)
        try {
          await this.post(batch)
        } catch {
          // D-M3-05：埋点失败只影响统计，不提示用户、不影响后续批次。
        }
      }
    })
  }
}
