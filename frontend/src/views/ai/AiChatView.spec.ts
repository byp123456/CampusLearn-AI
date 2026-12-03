import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'

vi.mock('@/api/ai', () => ({ postAiChat: vi.fn() }))
vi.mock('@/api/course', () => ({ fetchCourses: vi.fn() }))

import { postAiChat, type AiChatResponse } from '@/api/ai'
import { fetchCourses } from '@/api/course'
import { ApiError, ErrorCodes, NETWORK_ERROR_CODE } from '@/api/errors'
import type { CourseSummary, PageResult } from '@/api/types'

import AiChatView from './AiChatView.vue'

/**
 * M2 T2.13 `/ai` 答疑页组件测试 —— 2026-12-03 对话流改版（mock `@/api/ai` 与
 * `@/api/course`，不发真实请求）。
 *
 * 覆盖：页面骨架/课程选项、空态与页内历史标注、发送后 user+assistant 气泡、
 * 立即插入 loading 气泡与防重复提交、多轮追加且不把历史发给后端、FAQ 兜底、
 * AI_BUSY 热门课程 router-link、无引用/空答案防御、OLLAMA/NONE 兜底提示、
 * 1001/3003/6001/网络/401 转 system 错误气泡且可继续提问、空输入/超长校验、
 * Enter/Shift+Enter/Ctrl+Enter、新对话清空保留课程、课程列表失败降级。
 */

const postAiChatMock = vi.mocked(postAiChat)
const fetchCoursesMock = vi.mocked(fetchCourses)

const Empty = defineComponent({ render: () => h('div') })

const COURSE_A: CourseSummary = {
  courseId: 20001,
  title: 'Java 后端实战',
  category: '编程开发',
  difficulty: 'INTERMEDIATE',
  priceCent: 9900,
  studentCount: 12,
  status: 'ON_SHELF'
}
const COURSE_B: CourseSummary = {
  courseId: 20002,
  title: 'MySQL 性能优化',
  category: '数据库',
  difficulty: 'ADVANCED',
  priceCent: 12900,
  studentCount: 8,
  status: 'ON_SHELF'
}

const COURSE_PAGE: PageResult<CourseSummary> = {
  records: [COURSE_A, COURSE_B],
  page: 1,
  pageSize: 100,
  total: 2,
  totalPages: 1
}

const SUCCESS_RESPONSE: AiChatResponse = {
  answer: 'Spring Boot 通过 @EnableAutoConfiguration 收集并加载候选配置类。',
  citations: [
    {
      documentId: 90001,
      chunkId: 900011,
      courseId: 20001,
      title: 'Spring Boot 核心机制.pdf',
      similarity: 0.87,
      snippet: '自动配置基于条件注解按需装配 Bean。'
    }
  ],
  confidence: 0.82,
  fallback: false,
  fallbackType: 'NONE',
  faqs: [],
  model: 'qwen-plus',
  latencyMs: 1650,
  traceId: 'trace-normal'
}

const QUESTION_ONE = 'Spring Boot 自动配置原理？'
const QUESTION_TWO = '这门课适合零基础吗？'

let activeWrapper: VueWrapper | null = null

async function createTestRouter(): Promise<Router> {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/ai', name: 'ai', component: AiChatView },
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/courses/:id', name: 'course-detail', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
  await router.push('/ai')
  await router.isReady()
  return router
}

async function mountView(): Promise<{ wrapper: VueWrapper; router: Router }> {
  const router = await createTestRouter()
  const wrapper = mount(AiChatView, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  activeWrapper = wrapper
  await flushPromises()
  return { wrapper, router }
}

function textareaOf(wrapper: VueWrapper) {
  return wrapper.find('textarea')
}

/** 输入问题并点击发送，等待响应/失败渲染完成。 */
async function ask(wrapper: VueWrapper, question = QUESTION_ONE): Promise<void> {
  await textareaOf(wrapper).setValue(question)
  await wrapper.find('[data-test="ai-submit"]').trigger('click')
  await flushPromises()
}

function allOf(wrapper: VueWrapper, selector: string) {
  return wrapper.findAll(selector)
}

function lastText(wrapper: VueWrapper, selector: string): string {
  const items = allOf(wrapper, selector)
  return items.length > 0 ? items[items.length - 1].text() : ''
}

beforeEach(() => {
  vi.clearAllMocks()
  fetchCoursesMock.mockResolvedValue(COURSE_PAGE)
})

afterEach(() => {
  activeWrapper?.unmount()
  activeWrapper = null
  document.body.innerHTML = ''
})

describe('对话流页面骨架与课程选项（M2 T2.13 改版）', () => {
  it('渲染页头/工具条/欢迎空态/页内历史标注/输入区，并从课程列表 API 加载选项', async () => {
    const { wrapper } = await mountView()

    expect(wrapper.find('.page-title').text()).toBe('AI 答疑')
    expect(wrapper.find('label[for="ai-question"]').text()).toContain('你的问题')
    expect(wrapper.find('label[for="ai-course-select"]').text()).toContain('课程范围')

    // 空态：对话流欢迎语，而不是旧的结果面板
    const welcome = wrapper.find('[data-test="ai-welcome"]')
    expect(welcome.exists()).toBe(true)
    expect(welcome.text()).toContain('从一个课程问题开始')
    expect(welcome.text()).toContain('零基础')

    // 页内历史标注：刷新清空 + P1 持久化
    const historyHint = wrapper.find('[data-test="ai-history-hint"]')
    expect(historyHint.text()).toContain('页内历史')
    expect(historyHint.text()).toContain('刷新清空')
    expect(historyHint.text()).toContain('P1')

    // 无障碍：消息区 aria-live、输入区 label、发送按钮可用
    expect(wrapper.find('[data-test="ai-messages"]').attributes('aria-live')).toBe('polite')
    expect(wrapper.find('[data-test="ai-char-count"]').text()).toContain('0 / 1000')
    expect(wrapper.find('[data-test="ai-submit"]').text()).toContain('发送')
    expect(wrapper.find('[data-test="ai-submit"]').attributes('disabled')).toBeUndefined()
    // 无历史时「新对话」不可用
    expect(wrapper.find('[data-test="ai-new-chat"]').attributes('disabled')).toBeDefined()

    expect(fetchCoursesMock).toHaveBeenCalledWith({ page: 1, pageSize: 100 })
    expect(wrapper.find('[data-test="ai-course-load-hint"]').exists()).toBe(false)

    // 展开下拉可见课程选项（Element Plus 下拉 teleport 到 body）
    await wrapper.find('[data-test="ai-course-select"] .el-select__wrapper').trigger('click')
    await flushPromises()
    const optionTexts = Array.from(document.querySelectorAll('.el-select-dropdown__item')).map(
      (item) => item.textContent ?? ''
    )
    expect(optionTexts.some((text) => text.includes('Java 后端实战'))).toBe(true)
    expect(optionTexts.some((text) => text.includes('MySQL 性能优化'))).toBe(true)
  })

  it('课程选择：默认「不限课程」不带 courseId，选中后请求体带 courseId，清空后恢复 undefined', async () => {
    postAiChatMock.mockResolvedValue(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    await ask(wrapper, QUESTION_ONE)
    expect(postAiChatMock).toHaveBeenNthCalledWith(1, {
      question: QUESTION_ONE,
      stream: false
    })

    const select = wrapper.findComponent({ name: 'ElSelect' })
    select.vm.$emit('update:modelValue', 20001)
    await flushPromises()

    await ask(wrapper, QUESTION_TWO)
    expect(postAiChatMock).toHaveBeenNthCalledWith(2, {
      question: QUESTION_TWO,
      courseId: 20001,
      stream: false
    })

    // 清空课程范围 → 回到「不限课程」，请求体不再带 courseId
    select.vm.$emit('update:modelValue', undefined)
    await flushPromises()
    await ask(wrapper, '数据库索引是什么？')
    expect(postAiChatMock).toHaveBeenNthCalledWith(3, {
      question: '数据库索引是什么？',
      stream: false
    })
  })
})

describe('发送问题与 AI 回答气泡', () => {
  it('发送后出现 user 气泡 + assistant 回答气泡（answer/引用/置信度/模型/耗时），并清空输入框', async () => {
    postAiChatMock.mockResolvedValue(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    await ask(wrapper, `  ${QUESTION_ONE}  `)

    // 单轮契约：只发当前问题（去空白），不带历史
    expect(postAiChatMock).toHaveBeenCalledTimes(1)
    expect(postAiChatMock).toHaveBeenCalledWith({ question: QUESTION_ONE, stream: false })

    const userBubbles = allOf(wrapper, '[data-test="ai-message-user"]')
    expect(userBubbles).toHaveLength(1)
    expect(userBubbles[0].text()).toContain(QUESTION_ONE)
    expect(userBubbles[0].text()).not.toContain('  Spring')

    const assistantBubbles = allOf(wrapper, '[data-test="ai-message-assistant"]')
    expect(assistantBubbles).toHaveLength(1)
    const bubbleText = assistantBubbles[0].text()
    expect(bubbleText).toContain('AI 回答')
    expect(bubbleText).toContain('置信度 82%')
    expect(bubbleText).toContain('模型 qwen-plus')
    expect(bubbleText).toContain('1650')
    expect(bubbleText).toContain('trace-normal')
    expect(wrapper.find('[data-test="ai-answer"]').text()).toContain('@EnableAutoConfiguration')

    const citations = wrapper.find('[data-test="ai-citations"]')
    expect(citations.exists()).toBe(true)
    expect(citations.text()).toContain('Spring Boot 核心机制.pdf')
    expect(citations.text()).toContain('相似度 87%')
    expect(citations.text()).toContain('自动配置基于条件注解按需装配 Bean。')
    expect(wrapper.find('[data-test="ai-citations-empty"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="ai-fallback-notice"]').exists()).toBe(false)

    // 输入框已清空；「新对话」变为可用
    expect((textareaOf(wrapper).element as HTMLTextAreaElement).value).toBe('')
    expect(wrapper.find('[data-test="ai-new-chat"]').attributes('disabled')).toBeUndefined()
    expect(wrapper.find('[data-test="ai-welcome"]').exists()).toBe(false)
  })

  it('提交后立即插入 user 气泡 + AI loading 气泡；loading 时禁止重复提交，成功后替换为回答', async () => {
    let resolveChat!: (value: AiChatResponse) => void
    postAiChatMock.mockImplementation(
      () =>
        new Promise<AiChatResponse>((resolve) => {
          resolveChat = resolve
        })
    )
    const { wrapper } = await mountView()

    await textareaOf(wrapper).setValue(QUESTION_ONE)
    await wrapper.find('[data-test="ai-submit"]').trigger('click')
    await flushPromises()

    // 立即出现用户气泡 + AI loading 气泡
    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(1)
    const loading = wrapper.find('[data-test="ai-loading"]')
    expect(loading.exists()).toBe(true)
    expect(loading.text()).toContain('正在检索课程知识库并生成回答')
    expect(allOf(wrapper, '[data-test="ai-answer"]')).toHaveLength(0)

    const submitButton = wrapper.find('[data-test="ai-submit"]')
    expect(submitButton.attributes('disabled')).toBeDefined()
    expect(submitButton.text()).toContain('回答中')

    // 发送中重复点击不重复请求
    await submitButton.trigger('click')
    await flushPromises()
    expect(postAiChatMock).toHaveBeenCalledTimes(1)

    resolveChat(SUCCESS_RESPONSE)
    await flushPromises()
    expect(wrapper.find('[data-test="ai-loading"]').exists()).toBe(false)
    expect(allOf(wrapper, '[data-test="ai-message-assistant"]')).toHaveLength(1)
    expect(wrapper.find('[data-test="ai-answer"]').text()).toContain('@EnableAutoConfiguration')
    expect(wrapper.find('[data-test="ai-submit"]').attributes('disabled')).toBeUndefined()
  })

  it('多轮追加页内历史，但每轮请求只带当前问题（历史不发给后端）', async () => {
    postAiChatMock.mockResolvedValue(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    await ask(wrapper, QUESTION_ONE)
    await ask(wrapper, QUESTION_TWO)

    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(2)
    expect(allOf(wrapper, '[data-test="ai-message-assistant"]')).toHaveLength(2)
    expect(allOf(wrapper, '[data-test="ai-message-user"]')[1].text()).toContain(QUESTION_TWO)

    expect(postAiChatMock).toHaveBeenCalledTimes(2)
    const secondPayload = postAiChatMock.mock.calls[1][0]
    expect(secondPayload).toEqual({ question: QUESTION_TWO, stream: false })
    expect(secondPayload).not.toHaveProperty('messages')
    expect(secondPayload).not.toHaveProperty('history')
    expect(secondPayload).not.toHaveProperty('sessionId')
  })

  it('FAQ 兜底：展示友好提示 + faqs（question/answer），不展示引用', async () => {
    postAiChatMock.mockResolvedValue({
      answer: '未找到足够可靠的课程资料，以下是相关常见问题。',
      citations: [],
      confidence: 0.21,
      fallback: true,
      fallbackType: 'FAQ',
      faqs: [
        { faqId: 7, question: '课程可以退款吗？', answer: '支付后 7 天内可申请退款。' },
        { faqId: 8, question: '如何加入学习？', answer: '在课程详情页点击「开始学习」即可。' }
      ],
      model: null,
      latencyMs: 120,
      traceId: 'trace-faq'
    } satisfies AiChatResponse)
    const { wrapper } = await mountView()

    await ask(wrapper, '退款政策是什么？')

    const notice = wrapper.find('[data-test="ai-fallback-notice"]')
    expect(notice.exists()).toBe(true)
    expect(notice.text()).toContain('常见问题')

    const faqBlock = wrapper.find('[data-test="ai-faq-list"]')
    expect(faqBlock.exists()).toBe(true)
    expect(faqBlock.text()).toContain('课程可以退款吗？')
    expect(faqBlock.text()).toContain('支付后 7 天内可申请退款。')
    expect(faqBlock.text()).toContain('如何加入学习？')

    const bubbleText = lastText(wrapper, '[data-test="ai-message-assistant"]')
    expect(bubbleText).toContain('FAQ 兜底')
    expect(bubbleText).toContain('置信度 21%')
    expect(wrapper.find('[data-test="ai-citations"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="ai-citations-empty"]').exists()).toBe(false)
  })

  it('AI_BUSY 降级：友好提示 + hotCourses 以 router-link 跳课程详情 + 不暴露内部枚举/错误码', async () => {
    postAiChatMock.mockResolvedValue({
      answer: 'AI 服务暂时繁忙，请稍后再试。',
      citations: [],
      confidence: 0,
      fallback: true,
      fallbackType: 'AI_BUSY',
      faqs: [],
      hotCourses: [
        { courseId: 20003, title: 'Redis 缓存实战', coverUrl: null },
        { courseId: 20004, title: 'Vue 3 组件化开发', coverUrl: null }
      ],
      circuitState: 'OPEN',
      model: null,
      latencyMs: 30
    } satisfies AiChatResponse)
    const { wrapper, router } = await mountView()

    await ask(wrapper, '什么是指数退避？')

    const notice = wrapper.find('[data-test="ai-fallback-notice"]')
    expect(notice.exists()).toBe(true)
    expect(notice.text()).toContain('AI 服务当前繁忙')
    const bubbleText = lastText(wrapper, '[data-test="ai-message-assistant"]')
    expect(bubbleText).toContain('服务熔断中')
    expect(bubbleText).toContain('AI 繁忙降级')

    // 热门课程以 router-link 渲染，可点击跳转课程详情
    const hotCourses = wrapper.find('[data-test="ai-hot-courses"]')
    expect(hotCourses.exists()).toBe(true)
    expect(hotCourses.text()).toContain('Redis 缓存实战')
    expect(hotCourses.text()).toContain('Vue 3 组件化开发')
    const hotCourseLinks = allOf(wrapper, '[data-test="ai-hot-course-link"]')
    expect(hotCourseLinks).toHaveLength(2)
    expect(hotCourseLinks[0].attributes('href')).toContain('/courses/20003')
    await hotCourseLinks[0].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/courses/20003')

    // 提供课程中心入口
    await wrapper.find('[data-test="ai-course-link"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/courses')

    // 不展示内部 fallbackType 枚举原值/错误码
    expect(wrapper.text()).not.toContain('AI_BUSY')
    expect(wrapper.text()).not.toContain('7002')
  })

  it('正常回答无引用且非兜底：展示「未返回引用」提示，不静默', async () => {
    postAiChatMock.mockResolvedValue({
      ...SUCCESS_RESPONSE,
      citations: [],
      answer: '这是一段没有引用来源的回答。'
    } satisfies AiChatResponse)
    const { wrapper } = await mountView()

    await ask(wrapper, QUESTION_ONE)

    const hint = wrapper.find('[data-test="ai-citations-empty"]')
    expect(hint.exists()).toBe(true)
    expect(hint.text()).toContain('未返回引用')
    expect(wrapper.find('[data-test="ai-citations"]').exists()).toBe(false)
  })

  it('空答案防御：answer 为空时展示重试提示，不白屏', async () => {
    postAiChatMock.mockResolvedValue({
      answer: '   ',
      citations: [],
      confidence: 0,
      fallback: true,
      fallbackType: 'NONE',
      faqs: []
    } satisfies AiChatResponse)
    const { wrapper } = await mountView()

    await ask(wrapper, '解释一下 CAP')

    expect(allOf(wrapper, '[data-test="ai-message-assistant"]')).toHaveLength(1)
    expect(wrapper.find('[data-test="ai-empty-answer"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="ai-empty-answer"]').text()).toContain('未收到有效回答')
    // 后续仍可继续提问
    expect(wrapper.find('[data-test="ai-submit"]').attributes('disabled')).toBeUndefined()
  })

  it('OLLAMA / NONE 兜底：分别展示本地模型降级与通用兜底提示', async () => {
    postAiChatMock
      .mockResolvedValueOnce({
        ...SUCCESS_RESPONSE,
        answer: '本地模型的简化回答。',
        citations: [],
        confidence: 0.3,
        fallback: true,
        fallbackType: 'OLLAMA',
        model: null
      } satisfies AiChatResponse)
      .mockResolvedValueOnce({
        ...SUCCESS_RESPONSE,
        answer: '未找到可靠内容，建议换个问法。',
        citations: [],
        confidence: 0,
        fallback: true,
        fallbackType: 'NONE',
        model: null
      } satisfies AiChatResponse)
    const { wrapper } = await mountView()

    await ask(wrapper, '这个问题有资料吗？')
    expect(wrapper.find('[data-test="ai-fallback-notice"]').text()).toContain('本地模型')

    await ask(wrapper, '再问一次')
    const notices = allOf(wrapper, '[data-test="ai-fallback-notice"]')
    expect(notices).toHaveLength(2)
    expect(notices[1].text()).toContain('未找到可靠内容')
  })
})

describe('错误态：system 气泡且可继续提问', () => {
  it('1001 参数错误：统一中文文案 + traceId（不含错误码），错误后仍可继续提问', async () => {
    postAiChatMock
      .mockRejectedValueOnce(
        new ApiError({
          code: ErrorCodes.PARAM_INVALID,
          message: '参数校验失败：question 长度应为 1–1000',
          httpStatus: 400,
          traceId: 'trace-param'
        })
      )
      .mockResolvedValueOnce(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    await ask(wrapper, '什么是 JVM？')

    // loading 气泡被替换为 system 错误气泡
    expect(wrapper.find('[data-test="ai-loading"]').exists()).toBe(false)
    const systemBubbles = allOf(wrapper, '[data-test="ai-message-system"]')
    expect(systemBubbles).toHaveLength(1)
    expect(systemBubbles[0].text()).toContain('问题不符合要求')
    expect(systemBubbles[0].text()).toContain('trace-param')
    expect(systemBubbles[0].text()).not.toContain('1001')
    expect(wrapper.find('[data-test="ai-submit"]').attributes('disabled')).toBeUndefined()

    // 错误后继续提问成功：历史保留 system 气泡并追加 assistant 回答
    await ask(wrapper, QUESTION_ONE)
    expect(allOf(wrapper, '[data-test="ai-message-system"]')).toHaveLength(1)
    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(2)
    expect(lastText(wrapper, '[data-test="ai-message-assistant"]')).toContain(
      '@EnableAutoConfiguration'
    )
  })

  it('3003 未开通与 6001 限流：分别展示「更换课程/不限课程」与等待秒数文案', async () => {
    postAiChatMock
      .mockRejectedValueOnce(
        new ApiError({
          code: ErrorCodes.LEARNING_NOT_ENTITLED,
          message: '请先购买/开通该课程',
          httpStatus: 403,
          traceId: 'trace-3003'
        })
      )
      .mockRejectedValueOnce(
        new ApiError({
          code: ErrorCodes.RATE_LIMITED,
          message: '请求过于频繁',
          httpStatus: 429,
          retryAfter: 12.4,
          traceId: 'trace-429'
        })
      )
    const { wrapper } = await mountView()

    await ask(wrapper, '课程文档在哪里？')
    let systemText = lastText(wrapper, '[data-test="ai-message-system"]')
    expect(systemText).toContain('暂无权使用该课程答疑')
    expect(systemText).toContain('不限课程')
    expect(systemText).toContain('trace-3003')

    await ask(wrapper, '课程文档在哪里？')
    systemText = lastText(wrapper, '[data-test="ai-message-system"]')
    expect(systemText).toContain('提问过于频繁')
    expect(systemText).toContain('13 秒后再试')
    expect(systemText).toContain('trace-429')
    expect(allOf(wrapper, '[data-test="ai-message-system"]')).toHaveLength(2)
  })

  it('网络异常/401：友好 system 气泡，不白屏且可继续使用', async () => {
    postAiChatMock
      .mockRejectedValueOnce(
        new ApiError({ code: NETWORK_ERROR_CODE, message: '网络异常，请检查网络连接后重试' })
      )
      .mockRejectedValueOnce(
        new ApiError({
          code: ErrorCodes.UNAUTHORIZED,
          message: '未登录或登录已失效，请重新登录',
          httpStatus: 401,
          traceId: 'trace-401'
        })
      )
    const { wrapper } = await mountView()

    await ask(wrapper, '什么是 IOC？')
    expect(lastText(wrapper, '[data-test="ai-message-system"]')).toContain('网络异常')

    await ask(wrapper, '再问一次')
    const systemText = lastText(wrapper, '[data-test="ai-message-system"]')
    expect(systemText).toContain('登录已失效')
    expect(systemText).toContain('trace-401')
    expect(wrapper.find('.page-title').text()).toBe('AI 答疑')
    expect(wrapper.find('[data-test="ai-submit"]').attributes('disabled')).toBeUndefined()
  })
})

describe('输入校验、键盘交互与新对话', () => {
  it('空输入/纯空白不发起请求并提示；输入合法内容后提示消失', async () => {
    const { wrapper } = await mountView()

    await wrapper.find('[data-test="ai-submit"]').trigger('click')
    await flushPromises()
    expect(postAiChatMock).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="ai-validation"]').text()).toContain('请输入')

    await textareaOf(wrapper).setValue('   ')
    await wrapper.find('[data-test="ai-submit"]').trigger('click')
    await flushPromises()
    expect(postAiChatMock).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="ai-validation"]').exists()).toBe(true)
    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(0)

    await textareaOf(wrapper).setValue('什么是 JVM？')
    await flushPromises()
    expect(wrapper.find('[data-test="ai-validation"]').exists()).toBe(false)
  })

  it('超长问题（1001 字）不发送，展示 1–1000 字校验提示', async () => {
    const { wrapper } = await mountView()

    await textareaOf(wrapper).setValue('a'.repeat(1001))
    await flushPromises()
    expect(wrapper.find('[data-test="ai-char-count"]').text()).toContain('1001 / 1000')

    await wrapper.find('[data-test="ai-submit"]').trigger('click')
    await flushPromises()
    expect(postAiChatMock).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="ai-validation"]').text()).toContain('1000')
    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(0)
  })

  it('Enter 发送、Ctrl/⌘+Enter 发送、Shift+Enter 仅换行不发送', async () => {
    postAiChatMock.mockResolvedValue(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    // Shift+Enter 换行：不发送
    await textareaOf(wrapper).setValue('第一行')
    await textareaOf(wrapper).trigger('keydown', { key: 'Enter', shiftKey: true })
    await flushPromises()
    expect(postAiChatMock).not.toHaveBeenCalled()

    // Enter 发送
    await textareaOf(wrapper).trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(postAiChatMock).toHaveBeenCalledTimes(1)
    expect(allOf(wrapper, '[data-test="ai-answer"]')).toHaveLength(1)

    // Ctrl+Enter 发送
    await textareaOf(wrapper).setValue(QUESTION_TWO)
    await textareaOf(wrapper).trigger('keydown', { key: 'Enter', ctrlKey: true })
    await flushPromises()
    expect(postAiChatMock).toHaveBeenCalledTimes(2)
    expect(allOf(wrapper, '[data-test="ai-answer"]')).toHaveLength(2)
  })

  it('新对话：清空页内历史回到欢迎空态，保留课程选择，再次提问仍带 courseId', async () => {
    postAiChatMock.mockResolvedValue(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    const select = wrapper.findComponent({ name: 'ElSelect' })
    select.vm.$emit('update:modelValue', 20001)
    await flushPromises()

    await ask(wrapper, QUESTION_ONE)
    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(1)
    expect(allOf(wrapper, '[data-test="ai-message-assistant"]')).toHaveLength(1)

    await wrapper.find('[data-test="ai-new-chat"]').trigger('click')
    await flushPromises()

    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(0)
    expect(allOf(wrapper, '[data-test="ai-message-assistant"]')).toHaveLength(0)
    expect(wrapper.find('[data-test="ai-welcome"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="ai-new-chat"]').attributes('disabled')).toBeDefined()

    // 课程选择保留：再次提问请求仍带 courseId
    await ask(wrapper, QUESTION_TWO)
    expect(postAiChatMock).toHaveBeenNthCalledWith(2, {
      question: QUESTION_TWO,
      courseId: 20001,
      stream: false
    })
    expect(allOf(wrapper, '[data-test="ai-message-user"]')).toHaveLength(1)
  })

  it('课程列表加载失败降级：展示提示，仍可「不限课程」提问', async () => {
    fetchCoursesMock.mockRejectedValue(
      new ApiError({ code: ErrorCodes.INTERNAL_ERROR, message: '服务内部异常' })
    )
    postAiChatMock.mockResolvedValue(SUCCESS_RESPONSE)
    const { wrapper } = await mountView()

    expect(fetchCoursesMock).toHaveBeenCalledTimes(1)
    const hint = wrapper.find('[data-test="ai-course-load-hint"]')
    expect(hint.exists()).toBe(true)
    expect(hint.text()).toContain('不影响提问')

    await ask(wrapper, QUESTION_ONE)
    expect(postAiChatMock).toHaveBeenCalledWith({ question: QUESTION_ONE, stream: false })
    expect(allOf(wrapper, '[data-test="ai-answer"]')).toHaveLength(1)
  })
})
