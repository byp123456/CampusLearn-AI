import { isApiError, ErrorCodes } from '@/api/errors'
import type { FileBizType } from '@/api/types'

/**
 * 文件上传/预览的纯函数工具（M1.6 / M1.8）。
 *
 * 与后端 `FileService` 对齐：
 * - 头像/课程封面：jpg/jpeg/png/webp/gif，≤5MB；
 * - 课程文档：pdf/md/markdown/docx/pptx/txt，≤20MB（服务端另限 20MB）；
 * - 课程视频（M1.8，bizType=COURSE_VIDEO）：mp4/webm，≤100MB。
 */

export const IMAGE_EXTENSIONS = ['jpg', 'jpeg', 'png', 'webp', 'gif'] as const
export const DOCUMENT_EXTENSIONS = ['pdf', 'md', 'markdown', 'docx', 'pptx', 'txt'] as const
export const VIDEO_EXTENSIONS = ['mp4', 'webm'] as const

/** 图片类业务（头像/封面）的上传上限（MB）。 */
export const IMAGE_MAX_SIZE_MB = 5
/** 课程文档上传上限（MB）。 */
export const DOCUMENT_MAX_SIZE_MB = 20
/** 课程视频上传上限（MB，M1.8）。 */
export const VIDEO_MAX_SIZE_MB = 100

const IMAGE_BIZ_TYPES: readonly FileBizType[] = ['AVATAR', 'COURSE_COVER']
const VIDEO_BIZ_TYPES: readonly FileBizType[] = ['COURSE_VIDEO']

/** 按业务类型返回允许的扩展名（小写、不含点）。 */
export function allowedExtensionsForBizType(bizType: FileBizType): readonly string[] {
  if (VIDEO_BIZ_TYPES.includes(bizType)) {
    return VIDEO_EXTENSIONS
  }
  return IMAGE_BIZ_TYPES.includes(bizType) ? IMAGE_EXTENSIONS : DOCUMENT_EXTENSIONS
}

/** 按业务类型返回大小上限（MB）。 */
export function maxSizeMBForBizType(bizType: FileBizType): number {
  if (VIDEO_BIZ_TYPES.includes(bizType)) {
    return VIDEO_MAX_SIZE_MB
  }
  return IMAGE_BIZ_TYPES.includes(bizType) ? IMAGE_MAX_SIZE_MB : DOCUMENT_MAX_SIZE_MB
}

/** `el-upload` 的 accept 字符串（扩展名形式，兼顾浏览器文件选择过滤）。 */
export function acceptForBizType(bizType: FileBizType): string {
  return allowedExtensionsForBizType(bizType)
    .map((ext) => `.${ext}`)
    .join(',')
}

/** 提取扩展名：文件名或 URL（自动去掉 query/hash），统一小写。 */
export function fileExtension(nameOrUrl?: string | null): string {
  if (!nameOrUrl) {
    return ''
  }
  let path = String(nameOrUrl).split('#')[0].split('?')[0]
  try {
    path = decodeURIComponent(path)
  } catch {
    // 非法百分号编码：保留原串即可，不影响扩展名判断。
  }
  const base = path.slice(path.lastIndexOf('/') + 1)
  const dot = base.lastIndexOf('.')
  if (dot <= 0 || dot === base.length - 1) {
    return ''
  }
  return base.slice(dot + 1).toLowerCase()
}

/** 从 URL/文件名提取可展示的名称（无扩展名时回退为「文件」）。 */
export function fileNameFromUrl(url?: string | null): string {
  if (!url) {
    return '文件'
  }
  const path = String(url).split('#')[0].split('?')[0]
  let base = path.slice(path.lastIndexOf('/') + 1)
  try {
    base = decodeURIComponent(base)
  } catch {
    // 忽略 decode 失败，保留原串。
  }
  return base || '文件'
}

/** 人类可读大小（B/KB/MB，KB/MB 保留 1 位并去掉多余的 .0）。 */
export function formatFileSize(bytes?: number | null): string {
  if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes < 0) {
    return '—'
  }
  if (bytes < 1024) {
    return `${bytes} B`
  }
  const kb = bytes / 1024
  if (kb < 1024) {
    return `${formatNumber(kb)} KB`
  }
  return `${formatNumber(kb / 1024)} MB`
}

function formatNumber(value: number): string {
  return value.toFixed(1).replace(/\.0$/, '')
}

export interface UploadValidationTarget {
  name?: string | null
  size?: number | null
}

export interface UploadValidationOptions {
  bizType: FileBizType
  /** 覆盖业务默认上限（MB）；不传则按 bizType 取 5/20。 */
  maxSizeMB?: number
}

/**
 * 上传前校验：空文件 → 扩展名 → 大小（与后端校验顺序一致）。
 *
 * @returns 错误文案；通过返回 null
 */
export function validateUploadFile(
  file: UploadValidationTarget,
  options: UploadValidationOptions
): string | null {
  if (typeof file.size !== 'number' || !Number.isFinite(file.size) || file.size <= 0) {
    return '不能上传空文件'
  }
  const allowed = allowedExtensionsForBizType(options.bizType)
  const ext = fileExtension(file.name)
  if (!ext || !allowed.includes(ext)) {
    const label = ext ? `.${ext}` : '（无扩展名）'
    return `不支持的文件类型 ${label}，仅支持：${allowed.map((item) => `.${item}`).join('、')}`
  }
  const maxSizeMB = options.maxSizeMB ?? maxSizeMBForBizType(options.bizType)
  const maxBytes = maxSizeMB * 1024 * 1024
  if (file.size > maxBytes) {
    return `文件大小不能超过 ${maxSizeMB}MB（当前 ${formatFileSize(file.size)}）`
  }
  return null
}

/** 上传失败 → 可展示文案（2002 角色限制 / 1001 服务端校验 / 401 会话失效）。 */
export function uploadErrorMessage(error: unknown): string {
  if (isApiError(error)) {
    if (error.code === ErrorCodes.FORBIDDEN) {
      return '当前角色无权限上传课程文件（仅教师/运营/管理员）'
    }
    if (error.code === ErrorCodes.UNAUTHORIZED) {
      return '登录已失效，请重新登录后上传'
    }
    if (error.code === ErrorCodes.PARAM_INVALID) {
      return error.message
    }
    return error.detailText ? `${error.message}（${error.detailText}）` : error.message
  }
  return '文件上传失败，请检查网络后重试'
}

// ---------------------------------------------------------------------------
// 展示分类（学生端预览列表 / 管理端文档列表）
// ---------------------------------------------------------------------------

export type FileKind = 'image' | 'pdf' | 'text' | 'word' | 'slide' | 'video' | 'other'

/** 归一文件种类：优先扩展名，其次 content-type。 */
export function fileKind(contentType?: string | null, nameOrUrl?: string | null): FileKind {
  const ext = fileExtension(nameOrUrl)
  if (ext === 'pdf') {
    return 'pdf'
  }
  if ((IMAGE_EXTENSIONS as readonly string[]).includes(ext)) {
    return 'image'
  }
  if ((VIDEO_EXTENSIONS as readonly string[]).includes(ext)) {
    return 'video'
  }
  if (ext === 'docx') {
    return 'word'
  }
  if (ext === 'pptx') {
    return 'slide'
  }
  if (ext === 'md' || ext === 'markdown' || ext === 'txt') {
    return 'text'
  }

  const type = (contentType ?? '').toLowerCase()
  if (type.includes('pdf')) {
    return 'pdf'
  }
  if (type.startsWith('image/')) {
    return 'image'
  }
  if (type.startsWith('video/')) {
    return 'video'
  }
  if (type.includes('wordprocessingml')) {
    return 'word'
  }
  if (type.includes('presentationml')) {
    return 'slide'
  }
  if (type.startsWith('text/') || type.includes('markdown')) {
    return 'text'
  }
  return 'other'
}

/** 文件种类展示名。 */
export function fileKindLabel(kind: FileKind): string {
  switch (kind) {
    case 'image':
      return '图片'
    case 'pdf':
      return 'PDF'
    case 'text':
      return '文本'
    case 'word':
      return 'Word 文档'
    case 'slide':
      return 'PPT 演示'
    case 'video':
      return '视频'
    default:
      return '文件'
  }
}

/** 浏览器可直接预览（PDF / 文本 / 图片 / 视频）；docx/pptx 需下载。 */
export function canPreviewInBrowser(kind: FileKind): boolean {
  return kind === 'pdf' || kind === 'text' || kind === 'image' || kind === 'video'
}
