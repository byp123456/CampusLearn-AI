import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'

import { ApiError } from '@/api/errors'
import {
  getRecommendations,
  postRecommendEvents,
  type RecommendationResult,
  type RecommendEvent,
  type RecommendScene
} from '@/api/recommend'
import { saveSession } from '@/utils/token'
import RecommendSection from './RecommendSection.vue'

/**
 * M3 T3.9 推荐区块组件测试（mock API，不依赖后端）：
 *
 * - 未登录（无 token）：不请求、不渲染（D-M3-07）；
 * - 登录成功：渲染标题/课程/理由/价格，渲染后上报 EXPOSURE（position 1-based、eventId 非空唯一）；
 * - 点击卡片：上报 CLICK（含 position）并跳转课程详情；
 * - 同一次渲染不重复上报；失败/空结果静默隐藏；
 * - COURSE_DETAIL：携带 courseId 且剔除当前课程。
 */

vi.mock('@/api/recommend', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/recommend')>()
  return {
    ...actual,
    getRecommendations: vi.fn(),
    postRecommendEvents: vi.fn()
  }
})

const mockedGetRecommendations = vi.mocked(getRecommendations)
const mockedPostRecommendEvents = vi.mocked(postRecommendEvents)

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i
const Empty = defineComponent({ render: () => h('div') })

const RESULT: RecommendationResult = {
  items: [
    {
      courseId: 20002,
      title: 'Spring Cloud 入门',
      coverUrl: 'https://oss.example.com/spring-cloud.jpg',
      priceCent: 12900,
      reason: '与你关注的标签「Java、Spring」匹配',
      reasonType: 'RULE_TAG',
      score: 0.76
    },
    {
      courseId: 20003,
      title: 'MySQL 性能优化',
      coverUrl: null,
      priceCent: 0,
      reason: '热门课程',
      reasonType: 'RULE_HOT',
      score: 0.5
    },
    {
      courseId: 20004,
      title: 'Vue 3 实战',
      coverUrl: null,
      priceCent: 9900,
      reason: '与最近学习的课程相似',
      reasonType: 'SIMILAR_COURSE',
      score: 0.42
    }
  ],
  explainText: '由 AI 生成，仅供学习参考',
  explainAvailable: true,
  fallback: false
}

interface SectionProps {
  scene: RecommendScene
  courseId?: number
  limit?: number
}

async function makeRouter() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/courses/:id', name: 'course-detail', component: Empty }
    ]
  })
  await router.push('/courses')
  await router.isReady()
  return router
}

async function mountSection(props: SectionProps = { scene: 'HOME' }) {
  const router = await makeRouter()
  const wrapper = mount(RecommendSection, {
    props,
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

function loginAsStudent(): void {
  saveSession({
    token: 'token-student',
    expiresAt: Date.now() + 600_000,
    user: { userId: 10001, nickname: '学生', role: 'STUDENT' }
  })
}

function postedEventsOfType(type: RecommendEvent['event']): RecommendEvent[] {
  return mockedPostRecommendEvents.mock.calls
    .flatMap((call) => call[0] as RecommendEvent[])
    .filter((event) => event.event === type)
}

beforeEach(() => {
  mockedGetRecommendations.mockReset()
  mockedPostRecommendEvents.mockReset()
  mockedPostRecommendEvents.mockResolvedValue({ ack: true, accepted: 0, duplicated: 0 })
})

afterEach(() => {
  window.localStorage.clear()
})

describe('RecommendSection（M3 T3.9）', () => {
  it('未登录（无 token）：不请求、不渲染', async () => {
    const { wrapper } = await mountSection()

    expect(mockedGetRecommendations).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(false)
    expect(mockedPostRecommendEvents).not.toHaveBeenCalled()

    wrapper.unmount()
  })

  it('登录成功：渲染课程/理由/价格/解释，并上报 EXPOSURE（position 1-based）', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockResolvedValue(RESULT)
    const { wrapper } = await mountSection()

    expect(mockedGetRecommendations).toHaveBeenCalledTimes(1)
    expect(mockedGetRecommendations).toHaveBeenCalledWith({
      scene: 'HOME',
      courseId: undefined,
      limit: 5
    })

    const section = wrapper.find('[data-test="recommend-section"]')
    expect(section.exists()).toBe(true)
    expect(section.attributes('data-scene')).toBe('HOME')
    expect(section.text()).toContain('为你推荐')
    expect(section.text()).toContain('Spring Cloud 入门')
    expect(section.text()).toContain('与你关注的标签「Java、Spring」匹配')
    expect(section.text()).toContain('标签匹配')
    expect(section.text()).toContain('¥129.00')
    expect(wrapper.find('[data-test="recommend-explain"]').text()).toContain('由 AI 生成')
    expect(wrapper.findAll('[data-test="recommend-item"]')).toHaveLength(3)

    const exposures = postedEventsOfType('EXPOSURE')
    expect(exposures).toHaveLength(3)
    exposures.forEach((event, index) => {
      expect(event.scene).toBe('HOME')
      expect(event.courseId).toBe(RESULT.items[index].courseId)
      expect(event.position).toBe(index + 1)
      expect(event.eventId).toBeTruthy()
      expect(UUID_PATTERN.test(event.eventId)).toBe(true)
      expect(event.clientTs).toBeTruthy()
      expect(Number.isNaN(Date.parse(event.clientTs ?? ''))).toBe(false)
    })
    expect(new Set(exposures.map((event) => event.eventId)).size).toBe(3)

    wrapper.unmount()
  })

  it('点击卡片：上报 CLICK（含 position）并跳转课程详情', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockResolvedValue(RESULT)
    const { wrapper, router } = await mountSection()

    await wrapper.findAll('[data-test="recommend-item"]')[1].trigger('click')
    await flushPromises()

    const clicks = postedEventsOfType('CLICK')
    expect(clicks).toHaveLength(1)
    expect(clicks[0]).toMatchObject({
      event: 'CLICK',
      scene: 'HOME',
      courseId: 20003,
      position: 2
    })
    expect(clicks[0].eventId).toBeTruthy()
    expect(router.currentRoute.value.name).toBe('course-detail')
    expect(router.currentRoute.value.params.id).toBe('20003')

    wrapper.unmount()
  })

  it('同一次渲染不重复上报曝光（重渲染不再发 EXPOSURE）', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockResolvedValue(RESULT)
    const { wrapper } = await mountSection()

    const exposureCallsAfterMount = mockedPostRecommendEvents.mock.calls.length
    await wrapper.setProps({ limit: 5 })
    await flushPromises()
    await flushPromises()

    expect(mockedGetRecommendations).toHaveBeenCalledTimes(1)
    expect(mockedPostRecommendEvents.mock.calls.length).toBe(exposureCallsAfterMount)
    expect(postedEventsOfType('EXPOSURE')).toHaveLength(3)

    wrapper.unmount()
  })

  it('请求失败：静默隐藏，不弹错、不影响页面', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockRejectedValue(
      new ApiError({ code: 7001, message: '服务内部异常，请稍后重试' })
    )
    const { wrapper } = await mountSection()

    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('服务内部异常')
    expect(wrapper.text()).not.toContain('失败')
    expect(mockedPostRecommendEvents).not.toHaveBeenCalled()

    wrapper.unmount()
  })

  it('空结果：静默隐藏，不渲染空态、不上报曝光', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockResolvedValue({
      items: [],
      explainAvailable: false,
      fallback: true
    })
    const { wrapper } = await mountSection()

    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(false)
    expect(mockedPostRecommendEvents).not.toHaveBeenCalled()

    wrapper.unmount()
  })

  it('COURSE_DETAIL：携带 courseId、剔除当前课程，曝光 position 重新从 1 编号', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockResolvedValue({
      ...RESULT,
      items: [
        {
          courseId: 20001,
          title: '当前课程（后端应排除）',
          coverUrl: null,
          priceCent: 9900,
          reason: '当前课程',
          reasonType: 'RULE_HOT',
          score: 0.9
        },
        ...RESULT.items.slice(0, 2)
      ]
    })
    const { wrapper } = await mountSection({ scene: 'COURSE_DETAIL', courseId: 20001 })

    expect(mockedGetRecommendations).toHaveBeenCalledWith({
      scene: 'COURSE_DETAIL',
      courseId: 20001,
      limit: 5
    })
    const section = wrapper.find('[data-test="recommend-section"]')
    expect(section.text()).toContain('相关课程')
    expect(section.text()).not.toContain('当前课程（后端应排除）')
    expect(wrapper.findAll('[data-test="recommend-item"]')).toHaveLength(2)

    const exposures = postedEventsOfType('EXPOSURE')
    expect(exposures.map((event) => event.courseId)).toEqual([20002, 20003])
    expect(exposures.map((event) => event.position)).toEqual([1, 2])
    expect(exposures.every((event) => event.scene === 'COURSE_DETAIL')).toBe(true)

    wrapper.unmount()
  })

  it('COURSE_DETAIL 缺少有效 courseId：不请求、不渲染', async () => {
    loginAsStudent()
    const { wrapper } = await mountSection({ scene: 'COURSE_DETAIL' })

    expect(mockedGetRecommendations).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('LLM 解释不可用（explainAvailable=false）时不展示解释文案，但推荐仍渲染', async () => {
    loginAsStudent()
    mockedGetRecommendations.mockResolvedValue({
      ...RESULT,
      explainText: '由 AI 生成，仅供学习参考',
      explainAvailable: false,
      fallback: true
    })
    const { wrapper } = await mountSection()

    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="recommend-explain"]').exists()).toBe(false)

    wrapper.unmount()
  })
})
