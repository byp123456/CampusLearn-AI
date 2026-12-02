import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import CourseDetail from './CourseDetail.vue'

/**
 * M1.8 免费试看（课程详情页）测试：
 *
 * - 章节「试看」标签 + 视频标记；试看章节点击播放原生 `<video controls>`（videoUrl）；
 * - 非试看且未开通 → 锁定提示，点击走学习入口（游客去登录 / 未购买引导下单）；
 * - 文档面板展示「试看」标签（游客仅见试看文档，由后端过滤）。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const COURSE = {
  courseId: 20001,
  title: 'Java 后端实战',
  teacherName: '张老师',
  category: '编程开发',
  major: '计算机科学与技术',
  difficulty: 'INTERMEDIATE',
  priceCent: 9900,
  studentCount: 12,
  status: 'ON_SHELF',
  description: '从 0 到 1 掌握 Spring Boot',
  chapters: [
    {
      chapterId: 30001,
      title: '第 1 章 环境准备（试看）',
      sortOrder: 1,
      videoUrl: 'https://oss.example.com/course/ch1.mp4',
      freePreview: true
    },
    {
      chapterId: 30002,
      title: '第 2 章 Spring 基础',
      sortOrder: 2,
      // MAJ-08/D-L-18：公开详情对非管理视角裁剪非试看章节 videoUrl（服务端返回 null）
      videoUrl: null,
      freePreview: false
    },
    {
      chapterId: 30003,
      title: '第 3 章 无视频章节',
      sortOrder: 3,
      freePreview: false
    }
  ]
}

const PUBLIC_DOCUMENTS = [
  {
    documentId: 70001,
    fileId: 90002,
    title: '课程大纲（试看）',
    url: 'https://oss.example.com/syllabus.pdf',
    contentType: 'application/pdf',
    sizeBytes: 2048,
    sortOrder: 0,
    freePreview: true
  }
]

const LEARNING_DETAIL = {
  courseId: 20001,
  title: 'Java 后端实战',
  coverUrl: null,
  totalChapters: 3,
  completedChapters: 0,
  progressPercent: 0,
  status: 'NOT_STARTED',
  lastChapterId: null,
  lastStudiedAt: null,
  completedAt: null,
  // 已开通学生：learning 接口返回全量章节 videoUrl（含非试看章节，MAJ-08/D-L-18）
  chapters: [
    {
      chapterId: 30001,
      title: '第 1 章 环境准备（试看）',
      sortOrder: 1,
      progressPercent: 0,
      status: 'NOT_STARTED',
      lastPositionSec: 0,
      videoUrl: 'https://oss.example.com/course/ch1.mp4',
      freePreview: true
    },
    {
      chapterId: 30002,
      title: '第 2 章 Spring 基础',
      sortOrder: 2,
      progressPercent: 0,
      status: 'NOT_STARTED',
      lastPositionSec: 0,
      videoUrl: 'https://oss.example.com/course/ch2-full.mp4',
      freePreview: false
    }
  ]
}

const ENROLLMENT = {
  enrollmentId: 70001,
  courseId: 20001,
  courseTitle: 'Java 后端实战',
  entitlementSource: 'PURCHASE',
  totalChapters: 3,
  status: 'NOT_STARTED',
  progressPercent: 0,
  enrolledAt: '2026-12-01T10:00:00+08:00'
}

interface RecordedRequest {
  url?: string
  method?: string
}

type ProbeOutcome = 'success' | 'entitlement' | 'unavailable'

interface StubOptions {
  probe?: ProbeOutcome
  enroll?: ProbeOutcome
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function stubApi(options: StubOptions = {}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const method = (config.method ?? 'get').toLowerCase()
    requests.push({ url: config.url, method })

    const respond = (data: unknown) => ({
      data: ok(data),
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })

    function fail(status: number, code: number, message: string) {
      throw Object.assign(new Error('Request failed'), {
        isAxiosError: true,
        config,
        response: {
          status,
          statusText: '',
          data: { code, message, data: null, traceId: `trace-${code}` },
          headers: {},
          config
        }
      })
    }

    if (config.url === '/courses/20001') {
      return respond(COURSE)
    }
    if (config.url === '/courses/20001/documents') {
      return respond(PUBLIC_DOCUMENTS)
    }
    if (config.url === '/learning/courses/20001' && method === 'get') {
      const probe = options.probe ?? 'entitlement'
      if (probe === 'success') {
        return respond(LEARNING_DETAIL)
      }
      if (probe === 'unavailable') {
        fail(404, 3001, '资源不存在')
      }
      fail(403, 3003, '请先购买/开通该课程')
    }
    if (config.url === '/learning/courses/20001/enroll' && method === 'post') {
      const enroll = options.enroll ?? 'entitlement'
      if (enroll === 'success') {
        return respond(ENROLLMENT)
      }
      if (enroll === 'unavailable') {
        fail(404, 3001, '资源不存在')
      }
      fail(403, 3003, '请先购买/开通该课程')
    }
    fail(404, 3001, '资源不存在')
    throw new Error('unreachable')
  }
  return requests
}

async function mountDetail() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/courses/:id', name: 'course-detail', component: CourseDetail },
      { path: '/learning/:courseId', name: 'learning-detail', component: Empty },
      { path: '/checkout/:courseId', name: 'checkout', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
  await router.push('/courses/20001')
  await router.isReady()
  const wrapper = mount(CourseDetail, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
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

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('课程详情免费试看（M1.8）', () => {
  it('章节展示「试看」标签；游客点击试看章节播放原生视频', async () => {
    stubApi()
    const { wrapper } = await mountDetail()

    expect(wrapper.findAll('[data-test="free-preview-tag"]')).toHaveLength(1)
    const firstChapter = wrapper.find('[data-test="chapter-item-30001"]')
    expect(firstChapter.text()).toContain('第 1 章 环境准备（试看）')
    expect(firstChapter.text()).toContain('试看')

    // 非试看章节展示锁定提示
    expect(wrapper.find('[data-test="chapter-item-30002"]').text()).toContain('非试看章节')

    await wrapper.find('[data-test="chapter-action-30001"]').trigger('click')
    await flushPromises()

    const player = wrapper.find('[data-test="chapter-video-player"]')
    expect(player.exists()).toBe(true)
    expect(player.attributes('src')).toBe('https://oss.example.com/course/ch1.mp4')
    expect(player.attributes('controls')).toBeDefined()

    // 再次点击收起
    await wrapper.find('[data-test="chapter-action-30001"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="chapter-video-player"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('游客点击非试看章节 → 引导去登录（带 redirect）', async () => {
    stubApi()
    const { wrapper, router } = await mountDetail()

    await wrapper.find('[data-test="chapter-action-30002"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/20001')

    wrapper.unmount()
  })

  it('未开通学生点击非试看章节 → enroll 3003 后引导去确认下单页', async () => {
    loginAsStudent()
    const requests = stubApi({ probe: 'entitlement', enroll: 'entitlement' })
    const { wrapper, router } = await mountDetail()

    await wrapper.find('[data-test="chapter-action-30002"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(requests.find((request) => request.url === '/learning/courses/20001/enroll')).toBeTruthy()
    expect(router.currentRoute.value.path).toBe('/checkout/20001')

    wrapper.unmount()
  })

  it('已开通学生：非试看章节不再锁定，视频地址来自学习接口（公开详情被裁剪）', async () => {
    loginAsStudent()
    stubApi({ probe: 'success' })
    const { wrapper } = await mountDetail()

    // 公开详情中非试看章节 videoUrl 被服务端裁剪为 null，但已开通学生不显示锁定提示
    expect(wrapper.find('[data-test="chapter-item-30002"]').text()).not.toContain('非试看章节')

    await wrapper.find('[data-test="chapter-action-30002"]').trigger('click')
    await flushPromises()

    const player = wrapper.find('[data-test="chapter-video-player"]')
    expect(player.exists()).toBe(true)
    // 全量 videoUrl 来自 GET /learning/courses/{id}，而不是被裁剪的公开详情
    expect(player.attributes('src')).toBe('https://oss.example.com/course/ch2-full.mp4')

    wrapper.unmount()
  })

  it('游客：非试看章节公开详情裁剪 videoUrl → 仅展示锁定提示，无法播放', async () => {
    stubApi()
    const { wrapper } = await mountDetail()

    const locked = wrapper.find('[data-test="chapter-item-30002"]')
    expect(locked.text()).toContain('非试看章节')
    // 视频标签只对可播放（含试看）章节展示
    await wrapper.find('[data-test="chapter-action-30002"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="chapter-video-player"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('文档面板展示「试看」标签（试看文档对游客开放）', async () => {
    stubApi()
    const { wrapper } = await mountDetail()

    const documents = wrapper.find('[data-test="course-documents"]')
    expect(documents.exists()).toBe(true)
    expect(documents.text()).toContain('课程大纲（试看）')
    expect(wrapper.findAll('[data-test="document-free-preview-tag"]').length).toBeGreaterThanOrEqual(1)

    wrapper.unmount()
  })
})
