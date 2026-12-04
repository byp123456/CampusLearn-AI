import { describe, expect, it } from 'vitest'

import { RECOMMEND_EVENT_BATCH_MAX, type RecommendEvent } from '@/api/recommend'
import { RecommendEventQueue, type RecommendEventQueueOptions } from './recommendEvents'

/**
 * M3 T3.9 推荐埋点队列单测：
 *
 * - EXPOSURE 按 1-based position 生成、重复 courseId 去重、eventId/clientTs 非空且唯一；
 * - CLICK 携带 position；
 * - 单批 ≤100、同一时刻只有一个 batch 在途（前次未完成时新事件排队）；
 * - 上报失败静默（不抛错、继续消费后续批次）；
 * - dispose 后不再入队（已排队批次仍会尽力发出）。
 */

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

function createQueue(overrides: RecommendEventQueueOptions = {}) {
  const batches: RecommendEvent[][] = []
  const queue = new RecommendEventQueue({
    post: async (events) => {
      batches.push(events)
    },
    now: () => new Date('2026-12-04T10:00:00.000Z'),
    ...overrides
  })
  return { queue, batches }
}

describe('RecommendEventQueue', () => {
  it('EXPOSURE：scene/courseId/position 1-based/eventId/clientTs 均正确', async () => {
    const { queue, batches } = createQueue()
    queue.reportExposures('HOME', [20002, 20003, 20004])
    await queue.waitForIdle()

    expect(batches).toHaveLength(1)
    const events = batches[0]
    expect(events).toHaveLength(3)
    expect(events.map((event) => event.position)).toEqual([1, 2, 3])
    expect(events.map((event) => event.courseId)).toEqual([20002, 20003, 20004])
    for (const event of events) {
      expect(event.event).toBe('EXPOSURE')
      expect(event.scene).toBe('HOME')
      expect(event.clientTs).toBe('2026-12-04T10:00:00.000Z')
      expect(UUID_PATTERN.test(event.eventId)).toBe(true)
    }
    expect(new Set(events.map((event) => event.eventId)).size).toBe(3)
    expect(batches).toHaveLength(1)
  })

  it('重复 courseId 去重，position 连续', async () => {
    const { queue, batches } = createQueue()
    queue.reportExposures('HOME', [20002, 20002, 20003])
    await queue.waitForIdle()

    const exposures = batches.flat().filter((event) => event.event === 'EXPOSURE')
    expect(exposures.map((event) => event.courseId)).toEqual([20002, 20003])
    expect(exposures.map((event) => event.position)).toEqual([1, 2])
  })

  it('CLICK：携带 scene/courseId/position', async () => {
    const { queue, batches } = createQueue()
    queue.reportClick('COURSE_DETAIL', 20002, 2)
    await queue.waitForIdle()

    expect(batches[0]).toHaveLength(1)
    expect(batches[0][0]).toMatchObject({
      courseId: 20002,
      event: 'CLICK',
      scene: 'COURSE_DETAIL',
      position: 2
    })
  })

  it('同一时刻只有一个 batch 在途：前一批未完成时新事件排队，完成后合并发送', async () => {
    const firstBatchGate: { release: (() => void) | null } = { release: null }
    const batches: RecommendEvent[][] = []
    let inFlight = 0
    let maxInFlight = 0
    const queue = new RecommendEventQueue({
      post: (events) => {
        batches.push(events)
        inFlight += 1
        maxInFlight = Math.max(maxInFlight, inFlight)
        return new Promise<void>((resolve) => {
          if (batches.length === 1) {
            firstBatchGate.release = () => {
              inFlight -= 1
              resolve()
            }
          } else {
            inFlight -= 1
            resolve()
          }
        })
      }
    })

    queue.reportExposures('HOME', [20002])
    // 让队列的串行调度进入第一批 post
    await Promise.resolve()
    expect(batches).toHaveLength(1)
    expect(batches[0].map((event) => event.event)).toEqual(['EXPOSURE'])

    // 第一批仍在途时追加 CLICK（不同 courseId）→ 必须排队等待
    queue.reportClick('HOME', 20003, 2)
    await Promise.resolve()
    expect(batches).toHaveLength(1)

    firstBatchGate.release?.()
    await queue.waitForIdle()

    expect(maxInFlight).toBe(1)
    expect(batches).toHaveLength(2)
    expect(batches[1].map((event) => event.event)).toEqual(['CLICK'])
  })

  it('单批不超过 100：105 条事件切为 100 + 5', async () => {
    const { queue, batches } = createQueue()
    const courseIds = Array.from({ length: 105 }, (_, index) => 10000 + index)
    queue.reportExposures('LEARNING', courseIds)
    await queue.waitForIdle()

    expect(batches.map((batch) => batch.length)).toEqual([100, 5])
    expect(batches.flat()).toHaveLength(105)
    expect(batches.reduce((count, batch) => count + batch.length, 0)).toBe(RECOMMEND_EVENT_BATCH_MAX + 5)
  })

  it('上报失败静默：不抛错，后续批次继续发送', async () => {
    let attempts = 0
    const queue = new RecommendEventQueue({
      post: async () => {
        attempts += 1
        if (attempts === 1) {
          throw new Error('network down')
        }
      }
    })

    expect(() => queue.reportExposures('HOME', [20002])).not.toThrow()
    await queue.waitForIdle()
    expect(attempts).toBe(1)

    // 失败后再入队仍可正常发送
    queue.reportClick('HOME', 20002, 1)
    await queue.waitForIdle()
    expect(attempts).toBe(2)
  })

  it('dispose 后不再入队；已排队批次仍尽力发出', async () => {
    const { queue, batches } = createQueue()
    queue.reportExposures('HOME', [20002])
    queue.dispose()
    queue.reportClick('HOME', 20002, 1)
    await queue.waitForIdle()

    expect(batches.flat().filter((event) => event.event === 'CLICK')).toHaveLength(0)
    expect(batches.flat().filter((event) => event.event === 'EXPOSURE')).toHaveLength(1)
  })
})
