import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import LearningDetail from './LearningDetail.vue'

/**
 * M1.8 学习详情页新增能力测试：
 *
 * - 章节视频播放器：选中章节带 `videoUrl` 时渲染原生 `<video controls>`；
 * - 已开通文档：加载 `GET /learning/courses/{id}/documents`（含非试看文档）并在「课程资料」Tab 展示；
 * - 文档接口失败 → 可重试空态，不阻塞学习主流程。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const DETAIL = {
  courseId: 20001,
  title: 'Java 后端实战',
  coverUrl: null,
  totalChapters: 2,
  completedChapters: 0,
  progressPercent: 0,
  status: 'IN_PROGRESS',
  lastChapterId: 30002,
  lastStudiedAt: '2026-12-01T10:05:00+08:00',
  completedAt: null,
  chapters: [
    {
      chapterId: 30001,
      title: '第 1 章 环境准备（试看）',
      sortOrder: 1,
      progressPercent: 100,
      status: 'COMPLETED',
      lastPositionSec: 0,
      lastStudiedAt: '2026-12-01T10:00:00+08:00',
      completedAt: '2026-12-01T10:00:00+08:00',
      videoUrl: 'https://oss.example.com/course/ch1.mp4',
      freePreview: true
    },
    {
      chapterId: 30002,
      title: '第 2 章 Spring 基础',
      sortOrder: 2,
      progressPercent: 40,
      status: 'IN_PROGRESS',
      lastPositionSec: 120,
      lastStudiedAt: '2026-12-01T10:05:00+08:00',
      completedAt: null,
      videoUrl: 'https://oss.example.com/course/ch2.mp4',
      freePreview: false
    }
  ]
}

const EMPTY_RECORDS = { records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 }

const DOCUMENTS = [
  {
    documentId: 70001,
    fileId: 90002,
    title: '课程大纲（试看）',
    url: 'https://oss.example.com/syllabus.pdf',
    contentType: 'application/pdf',
    sizeBytes: 2048,
    sortOrder: 0,
    freePreview: true
  },
  {
    documentId: 70002,
    fileId: 90003,
    title: '第 1 章完整讲义',
    url: 'https://oss.example.com/chapter1.pdf',
    contentType: 'application/pdf',
    sizeBytes: 4096,
    sortOrder: 1,
    freePreview: false
  }
]

interface RecordedRequest {
  url?: string
  method?: string
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function stubApi(options: { documentsError?: boolean } = {}): RecordedRequest[] {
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

    if (config.url === '/learning/courses/20001' && method === 'get') {
      return respond(DETAIL)
    }
    if (config.url === '/learning/courses/20001/records' && method === 'get') {
      return respond(EMPTY_RECORDS)
    }
    if (config.url === '/learning/courses/20001/documents' && method === 'get') {
      if (options.documentsError) {
        throw Object.assign(new Error('Request failed'), {
          isAxiosError: true,
          config,
          response: {
            status: 403,
            statusText: '',
            data: { code: 3003, message: '请先购买/开通该课程', data: null, traceId: 'trace-3003' },
            headers: {},
            config
          }
        })
      }
      return respond(DOCUMENTS)
    }
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: {
        status: 404,
        statusText: '',
        data: { code: 3001, message: '资源不存在', data: null, traceId: 'trace-404' },
        headers: {},
        config
      }
    })
  }
  return requests
}

async function mountDetail(options: { documentsError?: boolean } = {}) {
  saveSession({
    token: 'token-student',
    expiresAt: Date.now() + 600_000,
    user: { userId: 10001, nickname: '学生', role: 'STUDENT' }
  })
  const requests = stubApi(options)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/learning', name: 'learning', component: Empty },
      { path: '/learning/:courseId', name: 'learning-detail', component: LearningDetail },
      { path: '/courses/:id', name: 'course-detail', component: Empty }
    ]
  })
  await router.push('/learning/20001')
  await router.isReady()
  const wrapper = mount(LearningDetail, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  return { wrapper, requests }
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('学习详情：章节视频与已开通文档（M1.8）', () => {
  it('默认选中章节带 videoUrl → 渲染原生视频播放器（不再限制为试看）', async () => {
    const { wrapper } = await mountDetail()

    const panel = wrapper.find('[data-test="chapter-video-panel"]')
    expect(panel.exists()).toBe(true)
    expect(panel.text()).toContain('第 2 章 Spring 基础')

    const player = wrapper.find('[data-test="learning-video-player"]')
    expect(player.exists()).toBe(true)
    expect(player.attributes('src')).toBe('https://oss.example.com/course/ch2.mp4')
    expect(player.attributes('controls')).toBeDefined()

    wrapper.unmount()
  })

  it('切换章节后播放器 src 随选中章节更新；试看章节展示试看标签', async () => {
    const { wrapper } = await mountDetail()

    expect(wrapper.findAll('[data-test="chapter-free-preview-tag"]')).toHaveLength(1)

    await wrapper.find('[data-test="chapter-row-30001"]').trigger('click')
    await flushPromises()

    const player = wrapper.find('[data-test="learning-video-player"]')
    expect(player.attributes('src')).toBe('https://oss.example.com/course/ch1.mp4')

    wrapper.unmount()
  })

  it('课程资料 Tab：加载 GET /learning/courses/{id}/documents 并展示全部文档（含非试看）', async () => {
    const { wrapper, requests } = await mountDetail()

    const documentsRequest = requests.find(
      (request) => request.url === '/learning/courses/20001/documents'
    )
    expect(documentsRequest).toBeTruthy()

    const tab = wrapper.findAll('.el-tabs__item').find((item) => item.text().includes('课程资料'))
    expect(tab).toBeTruthy()
    await tab?.trigger('click')
    await flushPromises()

    const pane = wrapper.find('[data-test="documents-pane"]')
    expect(pane.exists()).toBe(true)
    expect(pane.text()).toContain('课程大纲（试看）')
    expect(pane.text()).toContain('第 1 章完整讲义')
    expect(pane.text()).toContain('已开通学习')
    expect(pane.findAll('a').length).toBeGreaterThanOrEqual(2)

    wrapper.unmount()
  })

  it('文档接口失败 → 「课程资料加载失败」可重试空态，不阻塞章节/记录', async () => {
    const { wrapper } = await mountDetail({ documentsError: true })

    const pane = wrapper.find('[data-test="documents-pane"]')
    expect(pane.text()).toContain('课程资料加载失败')
    expect(pane.text()).toContain('请先购买/开通该课程')
    // 学习主流程（章节/视频）不受影响
    expect(wrapper.find('[data-test="chapter-video-panel"]').exists()).toBe(true)

    wrapper.unmount()
  })
})
