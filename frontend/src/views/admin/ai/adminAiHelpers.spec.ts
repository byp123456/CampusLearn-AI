import { describe, expect, it } from 'vitest'

import { isIsoDateTime } from '../adminQuery'
import {
  buildFaqCreateBody,
  buildFaqUpdateBody,
  buildLowConfidenceParams,
  buildMetricsParams,
  createDefaultQualityQuery,
  createFaqForm,
  defaultMetricsRange,
  fallbackTypeLabel,
  fallbackTypeTagType,
  FAQ_ANSWER_MAX,
  FAQ_QUESTION_MAX,
  FALLBACK_TYPE_OPTIONS,
  faqFormFromItem,
  faqFormIssues,
  formatMetricNumber,
  formatSimilarity,
  METRICS_DEFAULT_DAYS,
  metricCardsFor,
  metricsRangeIssues,
  QUALITY_METRICS_CALIBER_TEXT,
  qualityQueryIssues,
  toIsoWithOffset
} from './adminAiHelpers'

/**
 * M3 T3.10 AI 运营页支撑逻辑单测：查询参数组装/校验、指标口径卡、兜底类型展示、FAQ 表单校验。
 *
 * 纯函数，不依赖组件与网络；组件 spec 覆盖渲染与交互。
 */

describe('指标口径卡（Spec §8）', () => {
  it('metrics=null 时六个指标仍展示口径提示，值显示 —（不伪造 0）', () => {
    const cards = metricCardsFor(null)
    expect(cards.map((card) => card.key)).toEqual([
      'chatTotal',
      'fallbackCount',
      'noCitationCount',
      'dashscopeFailureCount',
      'circuitOpenCount',
      'p95LatencyMs'
    ])
    expect(cards.every((card) => card.value === '—')).toBe(true)
    expect(cards.every((card) => card.hint.length > 0)).toBe(true)
  })

  it('指标值来自响应；p95 带 ms 单位；noCitationCount=0 如实展示 0', () => {
    const cards = metricCardsFor({
      chatTotal: 120,
      fallbackCount: 8,
      noCitationCount: 0,
      dashscopeFailureCount: 3,
      circuitOpenCount: 1,
      p95LatencyMs: 1830
    })
    const byKey = Object.fromEntries(cards.map((card) => [card.key, card]))
    expect(byKey.chatTotal.value).toBe('120')
    expect(byKey.fallbackCount.value).toBe('8')
    expect(byKey.noCitationCount.value).toBe('0')
    expect(byKey.p95LatencyMs.value).toBe('1830')
    expect(byKey.p95LatencyMs.unit).toBe('ms')
  })

  it('统一口径文案覆盖近似/自启动累计/0 值原因（Spec §8）', () => {
    expect(QUALITY_METRICS_CALIBER_TEXT).toContain('近似口径')
    expect(QUALITY_METRICS_CALIBER_TEXT).toContain('自进程启动累计')
    expect(QUALITY_METRICS_CALIBER_TEXT).toContain('noCitationCount 恒为 0')
    expect(QUALITY_METRICS_CALIBER_TEXT).toContain('非严格区间分位')
  })

  it('formatMetricNumber / formatSimilarity：非法值返回 —，相似度保留 4 位小数', () => {
    expect(formatMetricNumber(undefined)).toBe('—')
    expect(formatMetricNumber(Number.NaN)).toBe('—')
    expect(formatMetricNumber(12.9)).toBe('12')
    expect(formatSimilarity(0.41236)).toBe('0.4124')
    expect(formatSimilarity(null)).toBe('—')
  })
})

describe('低置信列表查询（§9.1）', () => {
  it('默认查询：page=1/pageSize=10，无筛选参数', () => {
    const params = buildLowConfidenceParams(createDefaultQualityQuery())
    expect(params).toEqual({ page: 1, pageSize: 10 })
  })

  it('courseId/from/to/fallbackType 进入 Query；空值不提交', () => {
    const params = buildLowConfidenceParams({
      courseId: '20001',
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T23:59:59+08:00',
      fallbackType: 'FAQ',
      page: 2,
      pageSize: 20
    })
    expect(params).toEqual({
      page: 2,
      pageSize: 20,
      courseId: 20001,
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T23:59:59+08:00',
      fallbackType: 'FAQ'
    })
  })

  it('校验：非法 courseId / ISO 时间 / 起止倒置给出阻断原因', () => {
    const issues = qualityQueryIssues({
      ...createDefaultQualityQuery(),
      courseId: 'abc',
      from: '2026-12-04T00:00:00+08:00',
      to: '2026-12-01T00:00:00+08:00'
    })
    expect(issues.join('\n')).toContain('课程 ID 需为正整数')
    expect(issues.join('\n')).toContain('开始时间不能晚于结束时间')

    const badTime = qualityQueryIssues({ ...createDefaultQualityQuery(), from: '2026-12-04' })
    expect(badTime[0]).toContain('开始时间需为 ISO-8601')

    expect(qualityQueryIssues(createDefaultQualityQuery())).toEqual([])
  })
})

describe('指标区间（§9.2）', () => {
  it('toIsoWithOffset 生成带时区偏移的 ISO-8601（可被 isIsoDateTime 解析）', () => {
    const iso = toIsoWithOffset(new Date(2026, 11, 4, 20, 41, 0))
    expect(isIsoDateTime(iso)).toBe(true)
    expect(iso).toContain('2026-12-04T20:41:00')
    expect(iso).toMatch(/[+-]\d{2}:\d{2}$/)
  })

  it('defaultMetricsRange：近 7 天、granularity=day、from < to', () => {
    const now = new Date(2026, 11, 4, 12, 0, 0)
    const range = defaultMetricsRange(now)
    expect(range.granularity).toBe('day')
    expect(isIsoDateTime(range.from)).toBe(true)
    expect(isIsoDateTime(range.to)).toBe(true)
    const diffDays = (Date.parse(range.to) - Date.parse(range.from)) / (24 * 60 * 60 * 1000)
    expect(diffDays).toBe(METRICS_DEFAULT_DAYS)
  })

  it('buildMetricsParams：携带 from/to/granularity；granularity 缺省补 day', () => {
    expect(
      buildMetricsParams({
        from: '2026-11-27T00:00:00+08:00',
        to: '2026-12-04T00:00:00+08:00',
        granularity: 'hour'
      })
    ).toEqual({
      from: '2026-11-27T00:00:00+08:00',
      to: '2026-12-04T00:00:00+08:00',
      granularity: 'hour'
    })
    expect(
      buildMetricsParams({
        from: '2026-11-27T00:00:00+08:00',
        to: '2026-12-04T00:00:00+08:00',
        granularity: '' as never
      }).granularity
    ).toBe('day')
  })

  it('metricsRangeIssues：必填与倒置校验', () => {
    expect(metricsRangeIssues({ from: '', to: '' })).toEqual([
      '请填写指标统计开始时间',
      '请填写指标统计结束时间'
    ])
    expect(
      metricsRangeIssues({
        from: '2026-12-04T00:00:00+08:00',
        to: '2026-12-01T00:00:00+08:00'
      })
    ).toEqual(['指标开始时间不能晚于结束时间'])
    expect(
      metricsRangeIssues({
        from: '2026-12-01T00:00:00+08:00',
        to: '2026-12-04T00:00:00+08:00'
      })
    ).toEqual([])
  })
})

describe('兜底类型展示（§6.1 枚举）', () => {
  it('下拉项顺序与契约枚举一致，中文标签可读', () => {
    expect(FALLBACK_TYPE_OPTIONS.map((item) => item.value)).toEqual([
      'NONE',
      'FAQ',
      'OLLAMA',
      'HOT_COURSE',
      'AI_BUSY'
    ])
    expect(FALLBACK_TYPE_OPTIONS.find((item) => item.value === 'FAQ')?.label).toBe('FAQ 兜底')
  })

  it('fallbackTypeLabel / fallbackTypeTagType：未知值兼容（不白屏）', () => {
    expect(fallbackTypeLabel('FAQ')).toBe('FAQ 兜底')
    expect(fallbackTypeLabel(null)).toBe('—')
    expect(fallbackTypeLabel('UNKNOWN')).toBe('UNKNOWN')
    expect(fallbackTypeTagType('AI_BUSY')).toBe('danger')
    expect(fallbackTypeTagType('UNKNOWN')).toBe('info')
  })
})

describe('FAQ 表单（§9.3/§9.4）', () => {
  it('默认表单：启用、空课程（全局）', () => {
    expect(createFaqForm()).toEqual({ question: '', answer: '', courseId: '', enabled: true })
  })

  it('编辑回填：FAQ 字段 → 表单（courseId null 回显为空）', () => {
    const form = faqFormFromItem({
      faqId: 7001,
      question: '如何申请补考？',
      answer: '联系任课教师。',
      courseId: null,
      enabled: false,
      createdAt: '2026-12-01T09:00:00+08:00',
      updatedAt: '2026-12-01T09:00:00+08:00'
    })
    expect(form).toEqual({
      question: '如何申请补考？',
      answer: '联系任课教师。',
      courseId: '',
      enabled: false
    })
  })

  it('校验：question/answer 必填与长度上限、courseId 正整数', () => {
    const issues = faqFormIssues(createFaqForm())
    expect(issues).toContain('请填写问题（question）')
    expect(issues).toContain('请填写回答（answer，人工撰写）')

    const tooLong = faqFormIssues({
      question: 'q'.repeat(FAQ_QUESTION_MAX + 1),
      answer: 'a'.repeat(FAQ_ANSWER_MAX + 1),
      courseId: 'abc',
      enabled: true
    })
    expect(tooLong).toContain(`问题不能超过 ${FAQ_QUESTION_MAX} 字`)
    expect(tooLong).toContain(`回答不能超过 ${FAQ_ANSWER_MAX} 字`)
    expect(tooLong).toContain('课程 ID 需为正整数（留空表示全局 FAQ）')

    expect(
      faqFormIssues({ question: '问题', answer: '回答', courseId: '20001', enabled: true })
    ).toEqual([])
  })

  it('请求体：trim 首尾空白；全局 FAQ 不带 courseId；更新显式携带 enabled', () => {
    const createBody = buildFaqCreateBody({
      question: '  Spring 循环依赖怎么解决？ ',
      answer: ' 使用构造器注入。 ',
      courseId: '',
      enabled: true
    })
    expect(createBody).toEqual({
      question: 'Spring 循环依赖怎么解决？',
      answer: '使用构造器注入。',
      courseId: undefined,
      enabled: true
    })

    const updateBody = buildFaqUpdateBody({
      question: '如何申请补考？',
      answer: '联系任课教师。',
      courseId: '20001',
      enabled: false
    })
    expect(updateBody).toEqual({
      question: '如何申请补考？',
      answer: '联系任课教师。',
      courseId: 20001,
      enabled: false
    })
  })
})
