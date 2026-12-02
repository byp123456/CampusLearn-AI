import { describe, expect, it } from 'vitest'

import { ApiError, ErrorCodes } from '@/api/errors'
import {
  acceptForBizType,
  canPreviewInBrowser,
  fileExtension,
  fileKind,
  fileKindLabel,
  fileNameFromUrl,
  formatFileSize,
  maxSizeMBForBizType,
  uploadErrorMessage,
  validateUploadFile
} from './file'

describe('文件扩展名与展示工具', () => {
  it('从文件名/URL 提取小写扩展名（忽略 query/hash）', () => {
    expect(fileExtension('课程大纲.PDF')).toBe('pdf')
    expect(fileExtension('https://oss.example.com/a/b/cover.PNG?x=1#top')).toBe('png')
    expect(fileExtension('noext')).toBe('')
    expect(fileExtension('.gitignore')).toBe('')
    expect(fileExtension(undefined)).toBe('')
  })

  it('从 URL 提取可展示文件名', () => {
    expect(fileNameFromUrl('https://oss.example.com/a/%E8%AF%BE%E7%A8%8B.pdf?x=1')).toBe('课程.pdf')
    expect(fileNameFromUrl('')).toBe('文件')
  })

  it('大小格式化：B/KB/MB 且去掉多余的 .0', () => {
    expect(formatFileSize(0)).toBe('0 B')
    expect(formatFileSize(512)).toBe('512 B')
    expect(formatFileSize(1024)).toBe('1 KB')
    expect(formatFileSize(1536)).toBe('1.5 KB')
    expect(formatFileSize(20 * 1024 * 1024)).toBe('20 MB')
    expect(formatFileSize(undefined)).toBe('—')
  })

  it('按 bizType 返回 accept 与大小上限（M1.8 含课程视频）', () => {
    expect(acceptForBizType('AVATAR')).toContain('.png')
    expect(acceptForBizType('COURSE_COVER')).not.toContain('.pdf')
    expect(acceptForBizType('COURSE_DOC')).toContain('.pdf')
    expect(acceptForBizType('COURSE_VIDEO')).toBe('.mp4,.webm')
    expect(maxSizeMBForBizType('AVATAR')).toBe(5)
    expect(maxSizeMBForBizType('COURSE_COVER')).toBe(5)
    expect(maxSizeMBForBizType('COURSE_DOC')).toBe(20)
    expect(maxSizeMBForBizType('COURSE_VIDEO')).toBe(100)
  })

  it('文件种类：扩展名优先、content-type 兜底，并给出预览能力', () => {
    expect(fileKind('application/octet-stream', 'https://x/a.pdf')).toBe('pdf')
    expect(fileKind('application/pdf')).toBe('pdf')
    expect(fileKind('', 'a.md')).toBe('text')
    expect(fileKind('text/plain')).toBe('text')
    expect(fileKind('', 'a.docx')).toBe('word')
    expect(fileKind('', 'a.pptx')).toBe('slide')
    expect(fileKind('image/webp')).toBe('image')
    expect(fileKind('', 'a.mp4')).toBe('video')
    expect(fileKind('video/webm')).toBe('video')
    expect(fileKind('application/zip', 'a.bin')).toBe('other')

    expect(fileKindLabel('pdf')).toBe('PDF')
    expect(fileKindLabel('word')).toBe('Word 文档')
    expect(fileKindLabel('video')).toBe('视频')
    expect(canPreviewInBrowser('pdf')).toBe(true)
    expect(canPreviewInBrowser('text')).toBe(true)
    expect(canPreviewInBrowser('video')).toBe(true)
    expect(canPreviewInBrowser('word')).toBe(false)
    expect(canPreviewInBrowser('slide')).toBe(false)
  })
})

describe('上传前本地校验（镜像后端 FileService）', () => {
  it('空文件、非法扩展名、超过 5MB 的图片均被拒绝', () => {
    expect(validateUploadFile({ name: 'a.png', size: 0 }, { bizType: 'AVATAR' })).toBe('不能上传空文件')
    expect(
      validateUploadFile({ name: 'a.pdf', size: 1024 }, { bizType: 'AVATAR' })
    ).toContain('不支持的文件类型')
    expect(
      validateUploadFile({ name: 'noext', size: 1024 }, { bizType: 'COURSE_DOC' })
    ).toContain('（无扩展名）')
    const tooLarge = validateUploadFile(
      { name: 'a.png', size: 6 * 1024 * 1024 },
      { bizType: 'COURSE_COVER' }
    )
    expect(tooLarge).toBe('文件大小不能超过 5MB（当前 6 MB）')
  })

  it('课程文档允许 md/docx/pptx/txt 且上限 20MB', () => {
    for (const name of ['a.pdf', 'a.md', 'a.markdown', 'a.docx', 'a.pptx', 'a.txt']) {
      expect(validateUploadFile({ name, size: 1024 }, { bizType: 'COURSE_DOC' })).toBeNull()
    }
    expect(
      validateUploadFile({ name: 'a.pdf', size: 21 * 1024 * 1024 }, { bizType: 'COURSE_DOC' })
    ).toContain('20MB')
  })

  it('课程视频（M1.8）：仅 mp4/webm，上限 100MB', () => {
    expect(validateUploadFile({ name: 'a.mp4', size: 1024 }, { bizType: 'COURSE_VIDEO' })).toBeNull()
    expect(validateUploadFile({ name: 'a.webm', size: 1024 }, { bizType: 'COURSE_VIDEO' })).toBeNull()
    expect(
      validateUploadFile({ name: 'a.mov', size: 1024 }, { bizType: 'COURSE_VIDEO' })
    ).toContain('不支持的文件类型')
    expect(
      validateUploadFile(
        { name: 'a.mp4', size: 101 * 1024 * 1024 },
        { bizType: 'COURSE_VIDEO' }
      )
    ).toBe('文件大小不能超过 100MB（当前 101 MB）')
  })

  it('maxSizeMB 可覆盖默认上限', () => {
    expect(
      validateUploadFile({ name: 'a.png', size: 2 * 1024 * 1024 }, { bizType: 'AVATAR', maxSizeMB: 1 })
    ).toContain('1MB')
  })
})

describe('上传错误文案', () => {
  it('403 提示角色限制，401 提示重新登录，1001 用服务端 message', () => {
    expect(
      uploadErrorMessage(new ApiError({ code: ErrorCodes.FORBIDDEN, message: '无权限' }))
    ).toContain('仅教师/运营/管理员')
    expect(
      uploadErrorMessage(new ApiError({ code: ErrorCodes.UNAUTHORIZED, message: '未登录' }))
    ).toContain('重新登录')
    expect(
      uploadErrorMessage(new ApiError({ code: ErrorCodes.PARAM_INVALID, message: '文件超过大小限制：20MB' }))
    ).toBe('文件超过大小限制：20MB')
    expect(uploadErrorMessage(new Error('boom'))).toContain('文件上传失败')
  })
})
