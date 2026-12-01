import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import CourseDocumentsPanel from './CourseDocumentsPanel.vue'

const originalAdapter = http.defaults.adapter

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

afterEach(() => {
  http.defaults.adapter = originalAdapter
})

describe('管理端课程文档面板（M1.6）', () => {
  it('渲染文档列表、预览能力与打开链接', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
      data: { code: 0, message: 'OK', data: DOCUMENTS, traceId: 'trace-ok' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })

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
    expect(text).toContain('POST /api/v1/courses/20001/documents')

    const links = wrapper.findAll('a.doc-open')
    expect(links).toHaveLength(2)
    expect(links[0].attributes('href')).toBe('https://oss.example.com/syllabus.pdf')
    expect(links[0].attributes('target')).toBe('_blank')

    wrapper.unmount()
  })
})
