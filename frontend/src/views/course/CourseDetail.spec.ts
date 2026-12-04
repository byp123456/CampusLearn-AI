import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import CourseDetail from './CourseDetail.vue'

const originalAdapter = http.defaults.adapter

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
  chapters: [{ chapterId: 1, title: '环境准备', sortOrder: 1 }]
}

const DOCUMENTS = [
  {
    documentId: 70001,
    fileId: 90002,
    title: '课程大纲',
    url: 'https://oss.example.com/syllabus.pdf',
    contentType: 'application/pdf',
    sizeBytes: 2048,
    sortOrder: 0
  },
  {
    documentId: 70002,
    fileId: 90003,
    title: '第一章讲义',
    url: 'https://oss.example.com/chapter1.docx',
    contentType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    sizeBytes: 4096,
    sortOrder: 1
  }
]

const Empty = defineComponent({ render: () => h('div') })

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
}

const RELATED_RECOMMENDATIONS = {
  items: [
    {
      courseId: 20001,
      title: 'Java 后端实战（不应出现于推荐）',
      coverUrl: null,
      priceCent: 9900,
      reason: '当前课程',
      reasonType: 'RULE_HOT',
      score: 0.9
    },
    {
      courseId: 20002,
      title: 'MySQL 性能优化',
      coverUrl: null,
      priceCent: 12900,
      reason: '与你关注的标签「Java、MySQL」匹配',
      reasonType: 'RULE_TAG',
      score: 0.7
    }
  ],
  explainText: '由 AI 生成，仅供学习参考',
  explainAvailable: true,
  fallback: false
}

function stubApi(options: { recommendations?: unknown } = {}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    requests.push({
      url: config.url,
      method: (config.method ?? 'get').toLowerCase(),
      params: config.params as Record<string, unknown> | undefined
    })
    let data: unknown
    if (config.url === '/courses/20001') {
      data = COURSE
    } else if (config.url === '/courses/20001/documents') {
      data = DOCUMENTS
    } else if (config.url === '/recommendations') {
      data = options.recommendations ?? { items: [], explainAvailable: false, fallback: true }
    } else if (config.url === '/recommendations/events') {
      data = { ack: true, accepted: 1, duplicated: 0 }
    } else {
      throw Object.assign(new Error('unexpected url'), {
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
    return {
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }
  }
  return requests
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

describe('课程详情：预览文档列表（M1.6）', () => {
  it('渲染公开课程文档，PDF 预览 / Word 下载', async () => {
    stubApi()
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: 'courses', component: Empty },
        { path: '/courses/:id', name: 'course-detail', component: CourseDetail },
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

    const text = wrapper.text()
    expect(text).toContain('课程资料')
    expect(text).toContain('课程大纲')
    expect(text).toContain('第一章讲义')
    expect(text).toContain('PDF')
    expect(text).toContain('Word 文档')
    expect(text).toContain('打开预览')
    expect(text).toContain('下载资料')

    const links = wrapper.findAll('[data-test="course-documents"] a')
    expect(links).toHaveLength(2)
    expect(links[0].attributes('href')).toBe('https://oss.example.com/syllabus.pdf')
    expect(links[0].attributes('target')).toBe('_blank')
    expect(links[1].attributes('href')).toBe('https://oss.example.com/chapter1.docx')

    wrapper.unmount()
  })

  it('无文档时不渲染课程资料区块', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      const data = config.url === '/courses/20001' ? COURSE : []
      return {
        data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: 'courses', component: Empty },
        { path: '/courses/:id', name: 'course-detail', component: CourseDetail }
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

    expect(wrapper.find('[data-test="course-documents"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('登录用户：底部展示「相关课程」（scene=COURSE_DETAIL，当前课程被剔除）', async () => {
    loginAsStudent()
    const requests = stubApi({ recommendations: RELATED_RECOMMENDATIONS })
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/courses', name: 'courses', component: Empty },
        { path: '/courses/:id', name: 'course-detail', component: CourseDetail },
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

    const request = requests.find((item) => item.url === '/recommendations')
    expect(request?.method).toBe('get')
    expect(request?.params).toEqual({ scene: 'COURSE_DETAIL', courseId: 20001, limit: 5 })

    const section = wrapper.find('[data-test="recommend-section"]')
    expect(section.exists()).toBe(true)
    expect(section.text()).toContain('相关课程')
    expect(section.text()).toContain('MySQL 性能优化')
    // 后端/前端双重防御：当前课程不出现在相关课程中
    expect(section.text()).not.toContain('不应出现于推荐')
    // 既有详情页内容不受推荐区块影响
    expect(wrapper.text()).toContain('课程章节')
    expect(requests.some((item) => item.url === '/recommendations/events')).toBe(true)

    wrapper.unmount()
  })
})
