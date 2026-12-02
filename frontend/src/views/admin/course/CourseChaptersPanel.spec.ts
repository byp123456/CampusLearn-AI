import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { confirmAction } from '@/utils/confirm'
import CourseChaptersPanel from './CourseChaptersPanel.vue'

/**
 * M1.8 管理端章节管理面板测试（`views/admin/course/CourseChaptersPanel.vue`）。
 *
 * 覆盖：列表渲染（试看/视频标记）、新增（含试看开关）请求形状、编辑更新、
 * 上移/下移全量排序、软删除正常路径与 422/5001 → force=true 二次确认路径。
 */

vi.mock('@/utils/confirm', () => ({
  confirmAction: vi.fn()
}))

const confirmMock = vi.mocked(confirmAction)
const originalAdapter = http.defaults.adapter

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
  data?: Record<string, unknown>
}

const CHAPTERS = [
  {
    chapterId: 30001,
    title: '第 1 章 环境准备',
    sortOrder: 1,
    videoUrl: 'https://oss.example.com/course/ch1.mp4',
    freePreview: true,
    deleted: false,
    deletedAt: null
  },
  {
    chapterId: 30002,
    title: '第 2 章 Spring 基础',
    sortOrder: 2,
    videoUrl: null,
    freePreview: false,
    deleted: false,
    deletedAt: null
  },
  {
    chapterId: 30003,
    title: '第 3 章 AOP',
    sortOrder: 3,
    videoUrl: null,
    freePreview: false,
    deleted: false,
    deletedAt: null
  }
]

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function parseBody(config: InternalAxiosRequestConfig): Record<string, unknown> | undefined {
  const data = config.data
  if (typeof data === 'string') {
    try {
      return JSON.parse(data) as Record<string, unknown>
    } catch {
      return undefined
    }
  }
  return typeof data === 'object' && data !== null ? (data as Record<string, unknown>) : undefined
}

interface StubOptions {
  /** 首次不带 force 的删除是否返回 422/5001“需二次确认” */
  forceDeleteRequired?: boolean
}

function stubApi(options: StubOptions = {}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const method = (config.method ?? 'get').toLowerCase()
    requests.push({
      url: config.url,
      method,
      params: config.params as Record<string, unknown> | undefined,
      data: parseBody(config)
    })

    const respond = (data: unknown) => ({
      data: ok(data),
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })

    if (config.url === '/courses/20001/chapters/manage') {
      return respond(CHAPTERS)
    }
    if (config.url === '/courses/20001/chapters' && method === 'post') {
      return respond({ ...CHAPTERS[0], chapterId: 30004, title: '第 4 章', sortOrder: 4 })
    }
    if (config.url?.startsWith('/courses/20001/chapters/order') && method === 'patch') {
      return respond(null)
    }
    if (/^\/courses\/20001\/chapters\/\d+$/.test(config.url ?? '') && method === 'put') {
      return respond({ ...CHAPTERS[0], title: '第 1 章 环境准备（更新）' })
    }
    if (/^\/courses\/20001\/chapters\/\d+$/.test(config.url ?? '') && method === 'delete') {
      const force = Boolean((config.params as Record<string, unknown> | undefined)?.force)
      if (options.forceDeleteRequired && !force) {
        throw Object.assign(new Error('Request failed'), {
          isAxiosError: true,
          config,
          response: {
            status: 422,
            statusText: '',
            data: {
              code: 5001,
              message: '该课程已有 3 名学习者，删除需二次确认（force=true，软删除并保留学习进度）',
              data: null,
              traceId: 'trace-force'
            },
            headers: {},
            config
          }
        })
      }
      return respond(null)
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

async function mountPanel() {
  const wrapper = mount(CourseChaptersPanel, {
    props: { courseId: 20001 },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  confirmMock.mockResolvedValue({ confirmed: true, reason: '' })
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  confirmMock.mockReset()
})

describe('章节管理面板（M1.8）', () => {
  it('渲染章节列表：标题/排序/试看标签/视频标记', async () => {
    stubApi()
    const wrapper = await mountPanel()

    const text = wrapper.text()
    expect(text).toContain('课程章节（课时）管理')
    expect(text).toContain('第 1 章 环境准备')
    expect(text).toContain('第 2 章 Spring 基础')
    expect(text).toContain('第 3 章 AOP')
    expect(text).toContain('试看')
    expect(text).toContain('已上传')
    expect(text).toContain('未上传')
    expect(wrapper.find('[data-test="chapter-table"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="chapters-empty"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('新增章节：标题/排序/试看开关 → POST body 含 freePreview', async () => {
    const requests = stubApi()
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-add"]').trigger('click')
    await flushPromises()

    const dialog = wrapper.find('[data-test="chapter-dialog"]')
    expect(dialog.exists()).toBe(true)
    await wrapper.find('[data-test="chapter-title-input"]').setValue('第 4 章 容器化部署')
    await wrapper.find('[data-test="chapter-sort-input"]').setValue('4')
    await wrapper.find('[data-test="chapter-free-preview"]').trigger('click')
    await flushPromises()

    await wrapper.find('[data-test="chapter-save"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const post = requests.find((request) => request.method === 'post')
    expect(post?.url).toBe('/courses/20001/chapters')
    expect(post?.data).toEqual({
      title: '第 4 章 容器化部署',
      sortOrder: 4,
      freePreview: true
    })

    // 保存后刷新列表
    expect(requests.filter((request) => request.url === '/courses/20001/chapters/manage')).toHaveLength(2)

    wrapper.unmount()
  })

  it('编辑章节：回填表单 → PUT 更新', async () => {
    const requests = stubApi()
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-edit-30001"]').trigger('click')
    await flushPromises()

    await wrapper.find('[data-test="chapter-title-input"]').setValue('第 1 章 环境准备（更新）')
    await wrapper.find('[data-test="chapter-save"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const put = requests.find((request) => request.method === 'put')
    expect(put?.url).toBe('/courses/20001/chapters/30001')
    expect(put?.data).toEqual({
      title: '第 1 章 环境准备（更新）',
      sortOrder: 1,
      videoUrl: 'https://oss.example.com/course/ch1.mp4',
      freePreview: true
    })

    wrapper.unmount()
  })

  it('上移/下移：PATCH .../chapters/order 传全量 chapterIds', async () => {
    const requests = stubApi()
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-move-down-30001"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const patch = requests.find((request) => request.method === 'patch')
    expect(patch?.url).toBe('/courses/20001/chapters/order')
    expect(patch?.data).toEqual({ chapterIds: [30002, 30001, 30003] })

    await wrapper.find('[data-test="chapter-move-up-30003"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const patches = requests.filter((request) => request.method === 'patch')
    expect(patches.at(-1)?.data).toEqual({ chapterIds: [30001, 30003, 30002] })

    wrapper.unmount()
  })

  it('删除：无学习者时一次 DELETE（force=false）', async () => {
    const requests = stubApi()
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-delete-30002"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const deletes = requests.filter((request) => request.method === 'delete')
    expect(deletes).toHaveLength(1)
    expect(deletes[0].params).toEqual({ force: false })
    expect(confirmMock).toHaveBeenCalledTimes(1)

    wrapper.unmount()
  })

  it('422/5001 需二次确认：确认后 force=true 重试（软删除，学习进度保留）', async () => {
    const requests = stubApi({ forceDeleteRequired: true })
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-delete-30002"]').trigger('click')
    await flushPromises()
    await flushPromises()
    await flushPromises()

    const deletes = requests.filter((request) => request.method === 'delete')
    expect(deletes).toHaveLength(2)
    expect(deletes[0].params).toEqual({ force: false })
    expect(deletes[1].params).toEqual({ force: true })
    // 两次确认：常规删除确认 + 422/5001「需二次确认」
    expect(confirmMock).toHaveBeenCalledTimes(2)
    expect(confirmMock.mock.calls[1][0].message).toContain('学习进度会保留')
    expect(wrapper.text()).toContain('第 1 章 环境准备')

    wrapper.unmount()
  })

  it('二次确认弹窗取消：不执行 force=true 重试', async () => {
    const requests = stubApi({ forceDeleteRequired: true })
    confirmMock
      .mockResolvedValueOnce({ confirmed: true, reason: '' })
      .mockResolvedValueOnce({ confirmed: false, reason: '' })
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-delete-30002"]').trigger('click')
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(requests.filter((request) => request.method === 'delete')).toHaveLength(1)
    expect(confirmMock).toHaveBeenCalledTimes(2)

    wrapper.unmount()
  })

  it('切换「显示已删除」→ GET includeDeleted=true（只读视图）', async () => {
    const requests = stubApi()
    const wrapper = await mountPanel()

    await wrapper.find('[data-test="chapter-deleted-toggle"]').setValue(true)
    await flushPromises()
    await flushPromises()

    const manageRequests = requests.filter(
      (request) => request.url === '/courses/20001/chapters/manage'
    )
    expect(manageRequests.at(-1)?.params).toEqual({ includeDeleted: true })
    expect(wrapper.find('[data-test="chapter-add"]').attributes('disabled')).toBeDefined()

    wrapper.unmount()
  })
})

