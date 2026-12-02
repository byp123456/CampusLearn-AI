import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import type { FileVO } from '@/api/types'
import FileUpload from '@/components/FileUpload.vue'
import CourseDocumentsPanel from './CourseDocumentsPanel.vue'

/**
 * 管理端课程文档面板（M1.6 + M1.8 试看开关）。
 *
 * 覆盖：文档列表渲染/预览能力/打开链接；M1.8 新增「免费试看」开关随
 * `POST /courses/{id}/documents` body（freePreview=true）提交。
 */

const apiMocks = vi.hoisted(() => ({ uploadFile: vi.fn() }))

vi.mock('@/api/file', () => ({ uploadFile: apiMocks.uploadFile }))
vi.mock('@/utils/feedback', () => ({
  notifySuccess: vi.fn(),
  notifyWarning: vi.fn(),
  notifyError: vi.fn(),
  notifyInfo: vi.fn()
}))

const originalAdapter = http.defaults.adapter

const DOCUMENTS = [
  {
    documentId: 70001,
    fileId: 90002,
    title: '课程大纲',
    url: 'https://oss.example.com/syllabus.pdf',
    contentType: 'application/pdf',
    sizeBytes: 2048,
    sortOrder: 0,
    freePreview: true
  },
  {
    documentId: 70002,
    fileId: 90003,
    title: '第一章讲义',
    url: 'https://oss.example.com/chapter1.docx',
    contentType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    sizeBytes: 4096,
    sortOrder: 1,
    freePreview: false
  }
]

const UPLOADED: FileVO = {
  fileId: 90009,
  fileKey: '2026/12/01/chapter2.pdf',
  url: 'https://oss.example.com/chapter2.pdf',
  originalName: 'chapter2.pdf',
  contentType: 'application/pdf',
  sizeBytes: 1024,
  bizType: 'COURSE_DOC'
}

let lastConfig: InternalAxiosRequestConfig | null = null

function respondList(): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
    data: { code: 0, message: 'OK', data: DOCUMENTS, traceId: 'trace-ok' },
    status: 200,
    statusText: 'OK',
    headers: {},
    config
  })
}

function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

beforeEach(() => {
  apiMocks.uploadFile.mockReset()
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('管理端课程文档面板（M1.6 / M1.8）', () => {
  it('渲染文档列表、预览能力与打开链接', async () => {
    respondList()

    const wrapper = mount(CourseDocumentsPanel, {
      props: { courseId: 20001 },
      attachTo: document.body
    })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('课程预览文档')
    expect(text).toContain('课程大纲')
    expect(text).toContain('第一章讲义')
    expect(text).toContain('可预览')
    expect(text).toContain('需下载')
    expect(text).toContain('试看')
    expect(text).toContain('仅学习者')
    expect(text).toContain('POST /api/v1/courses/20001/documents')

    const links = wrapper.findAll('a.doc-open')
    expect(links).toHaveLength(2)
    expect(links[0].attributes('href')).toBe('https://oss.example.com/syllabus.pdf')
    expect(links[0].attributes('target')).toBe('_blank')

    wrapper.unmount()
  })

  it('新增文档：免费试看开关随 body 提交 freePreview=true（M1.8）', async () => {
    apiMocks.uploadFile.mockResolvedValue(UPLOADED)
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      if (config.method === 'post') {
        lastConfig = config
        return {
          data: {
            code: 0,
            message: 'OK',
            data: { ...DOCUMENTS[0], documentId: 70003, title: '第二章讲义', freePreview: true },
            traceId: 'trace-ok'
          },
          status: 200,
          statusText: 'OK',
          headers: {},
          config
        }
      }
      return {
        data: { code: 0, message: 'OK', data: DOCUMENTS, traceId: 'trace-ok' },
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }

    const wrapper = mount(CourseDocumentsPanel, {
      props: { courseId: 20001 },
      attachTo: document.body
    })
    await flushPromises()

    const upload = wrapper.findComponent(FileUpload)
    const uploadVm = upload.vm as unknown as { handleFile: (file: File) => Promise<void> }
    await uploadVm.handleFile(
      new File(['pdf'], 'chapter2.pdf', { type: 'application/pdf' })
    )
    await flushPromises()

    await wrapper.find('[data-test="document-title"]').setValue('第二章讲义')
    await wrapper.find('[data-test="document-free-preview"]').trigger('click')
    await flushPromises()

    await wrapper.find('[data-test="document-add"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(lastConfig?.url).toBe('/courses/20001/documents')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({
      fileId: 90009,
      title: '第二章讲义',
      sortOrder: 2,
      freePreview: true
    })

    wrapper.unmount()
  })
})
