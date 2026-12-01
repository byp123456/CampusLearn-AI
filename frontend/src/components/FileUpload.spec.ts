import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'

import { ApiError, ErrorCodes } from '@/api/errors'
import type { FileVO } from '@/api/types'
import FileUpload from './FileUpload.vue'

const apiMocks = vi.hoisted(() => ({ uploadFile: vi.fn() }))

vi.mock('@/api/file', () => ({ uploadFile: apiMocks.uploadFile }))
vi.mock('@/utils/feedback', () => ({
  notifySuccess: vi.fn(),
  notifyWarning: vi.fn(),
  notifyError: vi.fn(),
  notifyInfo: vi.fn()
}))

const FILE_VO: FileVO = {
  fileId: 90001,
  fileKey: '2026/12/01/avatar.png',
  url: 'https://oss.example.com/avatar.png',
  originalName: 'avatar.png',
  contentType: 'image/png',
  sizeBytes: 5,
  bizType: 'AVATAR'
}

interface UploadVm {
  handleFile: (file: File) => Promise<void>
  retry: () => Promise<void>
  clear: () => void
}

function vmOf(wrapper: ReturnType<typeof mount>): UploadVm {
  return wrapper.vm as unknown as UploadVm
}

beforeEach(() => {
  vi.clearAllMocks()
})

describe('FileUpload 通用上传组件（M1.6）', () => {
  it('按 bizType 调用 uploadFile，并 emit url/fileId', async () => {
    apiMocks.uploadFile.mockResolvedValue(FILE_VO)
    const wrapper = mount(FileUpload, { props: { bizType: 'AVATAR', variant: 'avatar' } })
    const file = new File(['hello'], 'avatar.png', { type: 'image/png' })

    await vmOf(wrapper).handleFile(file)
    await flushPromises()

    expect(apiMocks.uploadFile).toHaveBeenCalledTimes(1)
    const [calledFile, bizType, options] = apiMocks.uploadFile.mock.calls[0]
    expect(calledFile).toBe(file)
    expect(bizType).toBe('AVATAR')
    expect(typeof options.onProgress).toBe('function')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([FILE_VO.url])
    expect(wrapper.emitted('update:fileId')?.[0]).toEqual([FILE_VO.fileId])
    expect(wrapper.emitted('uploaded')?.[0]).toEqual([FILE_VO])

    wrapper.unmount()
  })

  it('本地大小校验：超过 5MB 不发请求并显示错误', async () => {
    const wrapper = mount(FileUpload, { props: { bizType: 'COURSE_COVER', variant: 'image' } })
    const tooLarge = { name: 'cover.png', size: 6 * 1024 * 1024 } as File

    await vmOf(wrapper).handleFile(tooLarge)
    await flushPromises()

    expect(apiMocks.uploadFile).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('文件大小不能超过 5MB')
    expect(wrapper.text()).toContain('重试')

    wrapper.unmount()
  })

  it('课程文档使用 20MB 上限并允许 pdf', async () => {
    apiMocks.uploadFile.mockResolvedValue({
      ...FILE_VO,
      fileId: 90002,
      url: 'https://oss.example.com/syllabus.pdf',
      originalName: 'syllabus.pdf',
      contentType: 'application/pdf',
      bizType: 'COURSE_DOC'
    } satisfies FileVO)
    const wrapper = mount(FileUpload, { props: { bizType: 'COURSE_DOC', variant: 'document' } })
    const file = new File(['pdf'], 'syllabus.pdf', { type: 'application/pdf' })

    await vmOf(wrapper).handleFile(file)
    await flushPromises()

    expect(apiMocks.uploadFile.mock.calls[0][1]).toBe('COURSE_DOC')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([
      'https://oss.example.com/syllabus.pdf'
    ])
    await wrapper.setProps({ modelValue: 'https://oss.example.com/syllabus.pdf' })
    expect(wrapper.text()).toContain('syllabus.pdf')

    wrapper.unmount()
  })

  it('拒绝不支持的类型（头像只允许图片）', async () => {
    const wrapper = mount(FileUpload, { props: { bizType: 'AVATAR', variant: 'avatar' } })
    const pdf = new File(['pdf'], 'syllabus.pdf', { type: 'application/pdf' })

    await vmOf(wrapper).handleFile(pdf)
    await flushPromises()

    expect(apiMocks.uploadFile).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('不支持的文件类型')

    wrapper.unmount()
  })

  it('上传失败展示错误文案，可用同一文件重试', async () => {
    apiMocks.uploadFile
      .mockRejectedValueOnce(new ApiError({ code: ErrorCodes.FORBIDDEN, message: '无权限' }))
      .mockResolvedValueOnce(FILE_VO)
    const wrapper = mount(FileUpload, { props: { bizType: 'COURSE_DOC', variant: 'document' } })
    const file = new File(['pdf'], 'syllabus.pdf', { type: 'application/pdf' })

    await vmOf(wrapper).handleFile(file)
    await flushPromises()

    expect(wrapper.text()).toContain('仅教师/运营/管理员')
    expect(apiMocks.uploadFile).toHaveBeenCalledTimes(1)

    await vmOf(wrapper).retry()
    await flushPromises()

    expect(apiMocks.uploadFile).toHaveBeenCalledTimes(2)
    expect(apiMocks.uploadFile.mock.calls[1][0]).toBe(file)
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual([FILE_VO.url])

    wrapper.unmount()
  })

  it('已有 url 时渲染文件名与打开链接', () => {
    const wrapper = mount(FileUpload, {
      props: {
        bizType: 'COURSE_DOC',
        modelValue: 'https://oss.example.com/course/syllabus.pdf',
        variant: 'document'
      }
    })

    const link = wrapper.find('a')
    expect(link.attributes('href')).toBe('https://oss.example.com/course/syllabus.pdf')
    expect(link.attributes('target')).toBe('_blank')
    expect(wrapper.text()).toContain('syllabus.pdf')

    wrapper.unmount()
  })
})
