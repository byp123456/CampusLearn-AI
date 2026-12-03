import { describe, expect, it } from 'vitest'

import type { AiChatResponse } from '@/api/ai'
import { ApiError, ErrorCodes, NETWORK_ERROR_CODE } from '@/api/errors'
import {
  AI_HISTORY_NOTE,
  AI_QUESTION_MAX,
  AI_WELCOME_HINT,
  AI_WELCOME_TITLE,
  assistantCitations,
  assistantFaqs,
  assistantHotCourses,
  buildAiChatPayload,
  createAssistantLoadingMessage,
  createAssistantMessage,
  createSystemMessage,
  createUserMessage,
  describeAiChatError,
  emptyAnswerHint,
  fallbackTypeLabel,
  formatConfidence,
  formatSimilarity,
  hasAssistantMeta,
  hasUsableAiAnswer,
  resolveFallbackNotice,
  shouldShowCitationEmptyHint,
  shouldShowCourseFallbackAction,
  shouldShowFaqBlock,
  shouldShowHotCourseBlock,
  validateAiQuestion
} from './aiChat'

/**
 * `/ai` 答疑页纯函数单测：校验/载荷/格式化/错误与兜底文案口径，
 * 以及 2026-12-03 对话流改版新增的消息模型/气泡展示派生函数。
 */

function response(overrides: Partial<AiChatResponse> = {}): AiChatResponse {
  return {
    answer: '正常回答',
    citations: [],
    confidence: 0.8,
    fallback: false,
    fallbackType: 'NONE',
    faqs: [],
    ...overrides
  }
}

const CITATION = {
  documentId: 90001,
  chunkId: 900011,
  courseId: 20001,
  title: 'Spring Boot 核心机制.pdf',
  similarity: 0.87,
  snippet: '自动配置基于条件注解按需装配 Bean。'
}

const FAQ = { faqId: 7, question: '课程可以退款吗？', answer: '支付后 7 天内可申请退款。' }
const HOT_COURSE = { courseId: 20003, title: 'Redis 缓存实战', coverUrl: null }

describe('答疑问题校验（1–1000 字）', () => {
  it('空/纯空白不合法，给出输入引导', () => {
    expect(validateAiQuestion('')).toContain('请输入')
    expect(validateAiQuestion('   \n ')).toContain('请输入')
  })

  it('边界：1000 字合法，1001 字超长', () => {
    expect(validateAiQuestion('a'.repeat(AI_QUESTION_MAX))).toBeNull()
    expect(validateAiQuestion('a'.repeat(AI_QUESTION_MAX + 1))).toContain('1000')
  })

  it('普通问题合法（前后空白由载荷构造时去除）', () => {
    expect(validateAiQuestion('  Spring Boot 自动配置原理？  ')).toBeNull()
  })
})

describe('请求载荷构造', () => {
  it('去首尾空白、恒为 stream=false、不指定课程时不带 courseId', () => {
    expect(buildAiChatPayload('  什么是 JVM？  ')).toEqual({
      question: '什么是 JVM？',
      stream: false
    })
    expect(buildAiChatPayload('什么是 JVM？', null)).not.toHaveProperty('courseId')
  })

  it('仅正整数课程 ID 进入请求体（0/负数/小数/null 忽略）', () => {
    expect(buildAiChatPayload('问题', 20001)).toEqual({
      question: '问题',
      stream: false,
      courseId: 20001
    })
    for (const invalid of [0, -1, 2.5, null, undefined]) {
      expect(buildAiChatPayload('问题', invalid)).not.toHaveProperty('courseId')
    }
  })
})

describe('置信度/相似度/兜底标签格式化', () => {
  it('0–1 比例转百分比，越界收敛，非法值显示 —', () => {
    expect(formatConfidence(0.82)).toBe('82%')
    expect(formatConfidence(0)).toBe('0%')
    expect(formatConfidence(1)).toBe('100%')
    expect(formatConfidence(1.7)).toBe('100%')
    expect(formatConfidence(-0.2)).toBe('0%')
    expect(formatConfidence(Number.NaN)).toBe('—')
    expect(formatConfidence(null)).toBe('—')

    expect(formatSimilarity(0.8734)).toBe('87%')
    expect(formatSimilarity(undefined)).toBe('—')
  })

  it('兜底类型 → 中文标签（不暴露枚举原值）', () => {
    expect(fallbackTypeLabel('NONE')).toBe('正常回答')
    expect(fallbackTypeLabel('FAQ')).toBe('FAQ 兜底')
    expect(fallbackTypeLabel('OLLAMA')).toBe('本地模型降级')
    expect(fallbackTypeLabel('HOT_COURSE')).toBe('热门课程兜底')
    expect(fallbackTypeLabel('AI_BUSY')).toBe('AI 繁忙降级')
    expect(fallbackTypeLabel(undefined)).toBe('—')
  })
})

describe('兜底提示（§8.3 兜底矩阵）', () => {
  it('正常回答不显示提示', () => {
    expect(resolveFallbackNotice('NONE', false)).toBeNull()
  })

  it('FAQ/AI_BUSY/HOT_COURSE 为 warning 友好提示，OLLAMA 为 info', () => {
    expect(resolveFallbackNotice('FAQ', true)).toMatchObject({ type: 'warning' })
    expect(resolveFallbackNotice('FAQ', true)?.text).toContain('常见问题')
    expect(resolveFallbackNotice('AI_BUSY', true)?.text).toContain('AI 服务当前繁忙')
    expect(resolveFallbackNotice('HOT_COURSE', true)?.text).toContain('热门课程')
    expect(resolveFallbackNotice('OLLAMA', true)).toMatchObject({ type: 'info' })
  })

  it('fallback=true 但无类型时按「未找到可靠内容」兜底提示', () => {
    expect(resolveFallbackNotice(null, true)?.text).toContain('未找到可靠内容')
    expect(resolveFallbackNotice('NONE', true)?.text).toContain('未找到可靠内容')
  })
})

describe('空结果防御', () => {
  it('空/空白答案视为不可用（页面展示重试提示，不白屏）', () => {
    expect(hasUsableAiAnswer(null)).toBe(false)
    expect(hasUsableAiAnswer(undefined)).toBe(false)
    expect(hasUsableAiAnswer(response({ answer: '' }))).toBe(false)
    expect(hasUsableAiAnswer(response({ answer: '   ' }))).toBe(false)
    expect(hasUsableAiAnswer(response({ answer: '有内容的回答' }))).toBe(true)
    expect(emptyAnswerHint()).toContain('未收到有效回答')
  })
})

describe('错误文案（不暴露内部错误码/堆栈，保留 traceId）', () => {
  it('非 ApiError 给统一文案', () => {
    const info = describeAiChatError(new Error('boom: NullPointerException at ...'))
    expect(info.title).toBe('提问失败')
    expect(info.message).not.toContain('NullPointerException')
    expect(info.traceId).toBeUndefined()
  })

  it('1001 参数错误：提示 1–1000 字，展示 traceId 但不展示错误码', () => {
    const info = describeAiChatError(
      new ApiError({ code: ErrorCodes.PARAM_INVALID, message: '参数校验失败', traceId: 'trace-param' })
    )
    expect(info.title).toContain('问题不符合要求')
    expect(info.message).toContain('1000')
    expect(info.traceId).toBe('trace-param')
    expect(info.message).not.toContain('1001')
  })

  it('3003 未开通：提示更换课程或选择不限课程', () => {
    const info = describeAiChatError(
      new ApiError({ code: ErrorCodes.LEARNING_NOT_ENTITLED, message: '请先购买/开通该课程' })
    )
    expect(info.title).toContain('暂无权使用该课程')
    expect(info.message).toContain('不限课程')
  })

  it('6001 限流：有 Retry-After 时展示等待秒数（向上取整），否则提示稍后再试', () => {
    const withRetry = describeAiChatError(
      new ApiError({ code: ErrorCodes.RATE_LIMITED, message: '请求过于频繁', retryAfter: 12.4 })
    )
    expect(withRetry.title).toContain('提问过于频繁')
    expect(withRetry.message).toContain('13 秒')

    const withoutRetry = describeAiChatError(
      new ApiError({ code: ErrorCodes.RATE_LIMITED, message: '请求过于频繁' })
    )
    expect(withoutRetry.message).toContain('稍后')
  })

  it('7002 AI 不可用 / 网络异常：友好文案且不含内部错误码', () => {
    const unavailable = describeAiChatError(
      new ApiError({ code: ErrorCodes.AI_UNAVAILABLE, message: 'AI 服务不可用' })
    )
    expect(unavailable.title).toContain('AI 服务暂不可用')
    expect(unavailable.message).not.toContain('7002')

    const network = describeAiChatError(
      new ApiError({ code: NETWORK_ERROR_CODE, message: '网络异常，请检查网络连接后重试' })
    )
    expect(network.title).toBe('网络异常')

    const unauthorized = describeAiChatError(
      new ApiError({ code: ErrorCodes.UNAUTHORIZED, message: '未登录' })
    )
    expect(unauthorized.title).toContain('登录已失效')
  })

  it('请求超时（Axios timeout）：展示「请求超时」而非「网络异常」，不露技术细节', () => {
    const info = describeAiChatError(
      new ApiError({
        code: NETWORK_ERROR_CODE,
        message: '请求超时，请稍后重试',
        timeout: true
      })
    )
    expect(info.title).toBe('请求超时')
    expect(info.message).toContain('稍后重试')
    expect(info.message).not.toContain('timeout')
    expect(info.message).not.toContain('ECONNABORTED')
    // 非超时的网络错误仍展示「网络异常」，语义不被吞并
    const network = describeAiChatError(
      new ApiError({ code: NETWORK_ERROR_CODE, message: '网络异常，请检查网络连接后重试' })
    )
    expect(network.title).toBe('网络异常')
  })
})

describe('对话流消息模型（页内历史，不发后端）', () => {
  it('用户提问消息去首尾空白；AI 回答消息携带 response 且 answer 保留换行', () => {
    expect(createUserMessage(1, '  什么是 JVM？  ')).toEqual({
      id: 1,
      role: 'user',
      content: '什么是 JVM？'
    })

    const assistant = createAssistantMessage(2, response({ answer: '第一行\n第二行' }))
    expect(assistant).toMatchObject({
      id: 2,
      role: 'assistant',
      content: '第一行\n第二行',
      response: { answer: '第一行\n第二行' }
    })
    expect(assistant.loading).toBeUndefined()
  })

  it('loading 占位消息为 assistant + loading，成功后由页面按 id 替换', () => {
    expect(createAssistantLoadingMessage(3)).toEqual({
      id: 3,
      role: 'assistant',
      content: '',
      loading: true
    })
  })

  it('系统错误消息：统一中文文案 + traceId（不含内部错误码/堆栈）', () => {
    const message = createSystemMessage(4, {
      title: '提问过于频繁',
      message: '请 13 秒后再试',
      traceId: 'trace-429'
    })
    expect(message).toEqual({
      id: 4,
      role: 'system',
      content: '提问过于频繁：请 13 秒后再试',
      traceId: 'trace-429'
    })
    expect(message.content).not.toContain('6001')
  })

  it('空态/历史文案：示例问题 + 「页内历史，刷新清空；多轮会话持久化为 P1」', () => {
    expect(AI_WELCOME_TITLE).toContain('从一个课程问题开始')
    expect(AI_WELCOME_HINT).toContain('零基础')
    expect(AI_HISTORY_NOTE).toContain('页内历史')
    expect(AI_HISTORY_NOTE).toContain('刷新清空')
    expect(AI_HISTORY_NOTE).toContain('P1')
  })

  it('消息内容读取辅助：引用/FAQ/热门课程缺省为空数组，不抛错', () => {
    const user = createUserMessage(1, '问题')
    expect(assistantCitations(user)).toEqual([])
    expect(assistantFaqs(user)).toEqual([])
    expect(assistantHotCourses(user)).toEqual([])

    const assistantWithExtras = createAssistantMessage(
      2,
      response({
        fallback: true,
        fallbackType: 'FAQ',
        citations: [CITATION],
        faqs: [FAQ],
        hotCourses: [HOT_COURSE]
      })
    )
    expect(assistantCitations(assistantWithExtras)).toEqual([CITATION])
    expect(assistantFaqs(assistantWithExtras)).toEqual([FAQ])
    expect(assistantHotCourses(assistantWithExtras)).toEqual([HOT_COURSE])
  })
})

describe('对话流气泡展示派生（兜底渲染开关）', () => {
  it('FAQ 兜底才展示 faqs 块；正常回答/null 不展示', () => {
    expect(shouldShowFaqBlock(response({ fallback: true, fallbackType: 'FAQ' }))).toBe(true)
    expect(shouldShowFaqBlock(response())).toBe(false)
    expect(shouldShowFaqBlock(response({ fallback: true, fallbackType: 'AI_BUSY' }))).toBe(false)
    expect(shouldShowFaqBlock(null)).toBe(false)
  })

  it('热门课程块仅在 AI_BUSY/HOT_COURSE 且 hotCourses 非空时展示', () => {
    expect(
      shouldShowHotCourseBlock(response({ fallbackType: 'AI_BUSY', hotCourses: [HOT_COURSE] }))
    ).toBe(true)
    expect(
      shouldShowHotCourseBlock(response({ fallbackType: 'HOT_COURSE', hotCourses: [HOT_COURSE] }))
    ).toBe(true)
    expect(shouldShowHotCourseBlock(response({ fallbackType: 'AI_BUSY', hotCourses: [] }))).toBe(false)
    expect(
      shouldShowHotCourseBlock(response({ fallbackType: 'FAQ', hotCourses: [HOT_COURSE] }))
    ).toBe(false)
    expect(shouldShowHotCourseBlock(undefined)).toBe(false)
  })

  it('课程中心入口仅 AI_BUSY/HOT_COURSE；无引用提示仅「无引用且非兜底」', () => {
    expect(shouldShowCourseFallbackAction(response({ fallbackType: 'AI_BUSY' }))).toBe(true)
    expect(shouldShowCourseFallbackAction(response({ fallbackType: 'HOT_COURSE' }))).toBe(true)
    expect(shouldShowCourseFallbackAction(response())).toBe(false)

    expect(shouldShowCitationEmptyHint(response())).toBe(true)
    expect(shouldShowCitationEmptyHint(response({ citations: [CITATION] }))).toBe(false)
    expect(shouldShowCitationEmptyHint(response({ fallback: true, fallbackType: 'FAQ' }))).toBe(false)
    expect(shouldShowCitationEmptyHint(null)).toBe(false)
  })

  it('回答元信息：model/latencyMs/traceId 任一存在即展示，全缺省不展示', () => {
    expect(hasAssistantMeta(response())).toBe(false)
    expect(hasAssistantMeta(response({ model: 'qwen-plus' }))).toBe(true)
    expect(hasAssistantMeta(response({ latencyMs: 0 }))).toBe(true)
    expect(hasAssistantMeta(response({ traceId: 'trace-1' }))).toBe(true)
    expect(hasAssistantMeta(null)).toBe(false)
  })
})
