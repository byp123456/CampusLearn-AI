import { describe, expect, it } from 'vitest'

import {
  buildProgressPayload,
  clampDurationSec,
  clampPositionSec,
  clampProgressPercent,
  createClientTs,
  createLearningEventId,
  formatStudyDuration,
  LEARNING_DURATION_MAX_SEC,
  LEARNING_EVENT_ID_MAX_LENGTH,
  LEARNING_PROGRESS_MIN_INTERVAL_MS,
  pickChapterForLearning,
  ProgressReportThrottle,
  throttleHintMessage
} from './learningProgress'

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

describe('进度上报：字段收敛（§19.5）', () => {
  it('百分比收敛为 0–100 整数', () => {
    expect(clampProgressPercent(60)).toBe(60)
    expect(clampProgressPercent(60.4)).toBe(60)
    expect(clampProgressPercent(60.6)).toBe(61)
    expect(clampProgressPercent(120)).toBe(100)
    expect(clampProgressPercent(-5)).toBe(0)
    expect(clampProgressPercent(Number.NaN)).toBe(0)
    expect(clampProgressPercent('72')).toBe(72)
  })

  it('学习时长收敛为 0–3600 秒（上限截断）', () => {
    expect(clampDurationSec(120)).toBe(120)
    expect(clampDurationSec(-1)).toBe(0)
    expect(clampDurationSec(99_999)).toBe(LEARNING_DURATION_MAX_SEC)
    expect(LEARNING_DURATION_MAX_SEC).toBe(3600)
  })

  it('播放位置收敛为 ≥0 整数', () => {
    expect(clampPositionSec(320)).toBe(320)
    expect(clampPositionSec(-8)).toBe(0)
    expect(clampPositionSec('12.6')).toBe(13)
  })

  it('eventId 为 UUID v4（≤64 字符），clientTs 为 ISO-8601', () => {
    const eventId = createLearningEventId()
    expect(eventId).toMatch(UUID_V4)
    expect(eventId.length).toBeLessThanOrEqual(LEARNING_EVENT_ID_MAX_LENGTH)
    expect(createLearningEventId()).not.toBe(eventId)

    const clientTs = createClientTs(new Date('2026-12-01T02:00:00.000Z'))
    expect(clientTs).toBe('2026-12-01T02:00:00.000Z')
  })
})

describe('buildProgressPayload：请求体（§19.5）', () => {
  it('必填 progressPercent + 可选 positionSec/durationSec；自动生成 eventId/clientTs', () => {
    const payload = buildProgressPayload({
      progressPercent: 150,
      durationSec: 99_999,
      positionSec: -1,
      now: new Date('2026-12-01T02:00:00.000Z')
    })

    expect(payload.progressPercent).toBe(100)
    expect(payload.durationSec).toBe(3600)
    expect(payload.positionSec).toBe(0)
    expect(payload.eventId).toMatch(UUID_V4)
    expect(payload.clientTs).toBe('2026-12-01T02:00:00.000Z')
  })

  it('只传百分比时不含可选字段', () => {
    const payload = buildProgressPayload({ progressPercent: 30, eventId: 'evt-fixed' })
    expect(payload).toMatchObject({ progressPercent: 30, eventId: 'evt-fixed' })
    expect('durationSec' in payload).toBe(false)
    expect('positionSec' in payload).toBe(false)
  })

  it('eventId 超长时截断到 64 字符以内', () => {
    const payload = buildProgressPayload({ progressPercent: 10, eventId: 'x'.repeat(120) })
    expect(payload.eventId).toHaveLength(LEARNING_EVENT_ID_MAX_LENGTH)
  })

  it('不传 eventId 时每次生成新的 UUID（记录去重键不重复）', () => {
    const first = buildProgressPayload({ progressPercent: 10 })
    const second = buildProgressPayload({ progressPercent: 10 })
    expect(first.eventId).not.toBe(second.eventId)
  })
})

describe('ProgressReportThrottle：同一章节 30s 节流（D-L-05）', () => {
  it('默认窗口 30s：窗口内不重复上报，窗口后恢复', () => {
    expect(LEARNING_PROGRESS_MIN_INTERVAL_MS).toBe(30_000)
    const throttle = new ProgressReportThrottle()
    const start = 1_000_000

    expect(throttle.canReport(30001, start)).toBe(true)
    throttle.markReported(30001, start)

    expect(throttle.canReport(30001, start + 1)).toBe(false)
    expect(throttle.canReport(30001, start + 29_999)).toBe(false)
    expect(throttle.remainingMs(30001, start + 29_999)).toBe(1)
    expect(throttle.canReport(30001, start + LEARNING_PROGRESS_MIN_INTERVAL_MS)).toBe(true)
  })

  it('不同章节互不影响', () => {
    const throttle = new ProgressReportThrottle()
    const now = 5_000_000
    throttle.markReported(30001, now)
    expect(throttle.canReport(30001, now)).toBe(false)
    expect(throttle.canReport(30002, now)).toBe(true)
  })

  it('reset 清空节流状态；提示文案带剩余秒数', () => {
    const throttle = new ProgressReportThrottle()
    throttle.markReported(30001)
    expect(throttle.canReport(30001)).toBe(false)
    throttle.reset()
    expect(throttle.canReport(30001)).toBe(true)

    expect(throttleHintMessage(1_500)).toContain('2 秒')
    expect(throttleHintMessage(1)).toContain('1 秒')
  })

  it('支持自定义窗口（便于测试/后续配置化）', () => {
    const throttle = new ProgressReportThrottle(1_000)
    throttle.markReported(1, 0)
    expect(throttle.canReport(1, 500)).toBe(false)
    expect(throttle.canReport(1, 1_000)).toBe(true)
  })
})

describe('pickChapterForLearning：默认章节选择', () => {  const chapters = [
    { chapterId: 1, status: 'COMPLETED' },
    { chapterId: 2, status: 'IN_PROGRESS' },
    { chapterId: 3, status: 'NOT_STARTED' }
  ]

  it('优先上次学习的章节', () => {
    expect(pickChapterForLearning(chapters, 3)).toBe(3)
    expect(pickChapterForLearning(chapters, 2)).toBe(2)
  })

  it('上次章节不在列表中时，回退第一个未完成章节', () => {
    expect(pickChapterForLearning(chapters, 999)).toBe(2)
    expect(pickChapterForLearning(chapters, null)).toBe(2)
  })

  it('全部完成时选第一章；空列表返回 null', () => {
    expect(
      pickChapterForLearning([
        { chapterId: 11, status: 'COMPLETED' },
        { chapterId: 12, status: 'COMPLETED' }
      ])
    ).toBe(11)
    expect(pickChapterForLearning([])).toBeNull()
  })
})

describe('formatStudyDuration：学习记录时长展示', () => {
  it('秒 / 分钟 / 分秒', () => {
    expect(formatStudyDuration(0)).toBe('0 秒')
    expect(formatStudyDuration(45)).toBe('45 秒')
    expect(formatStudyDuration(60)).toBe('1 分钟')
    expect(formatStudyDuration(1200)).toBe('20 分钟')
    expect(formatStudyDuration(125)).toBe('2 分 5 秒')
  })

  it('非法值兜底为 0 秒', () => {
    expect(formatStudyDuration(Number.NaN)).toBe('0 秒')
    expect(formatStudyDuration(null)).toBe('0 秒')
    expect(formatStudyDuration(-5)).toBe('0 秒')
  })
})
