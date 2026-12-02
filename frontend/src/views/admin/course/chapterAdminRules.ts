import type {
  ChapterAdminVO,
  ChapterCreateRequest,
  ChapterUpdateRequest
} from '@/api/types'
import { CHAPTER_FORCE_DELETE_MESSAGE, isChapterForceDeleteRequired } from '@/api/errors'

/**
 * 管理端章节管理纯函数（M1.8，`Implements.md` §19 D-L-12）。
 *
 * 与后端对齐：
 * - `ChapterCreateRequest`：title 必填 ≤128、sortOrder ≥0（缺省服务端追加末尾）；
 * - `ChapterUpdateRequest`：字段均可选，`freePreview`/`videoUrl` 为空表示不修改；
 * - 排序 `PATCH .../chapters/order` 传**全量 chapterIds**（顺序即新 sortOrder 1..n）；
 * - 删除为软删除：课程已有学习者返回 422/5001 → 二次确认后 `force=true` 重试。
 */

export const CHAPTER_TITLE_MAX = 128
export const CHAPTER_SORT_MAX = 9999
export const CHAPTER_VIDEO_URL_MAX = 1024

export interface ChapterFormState {
  title: string
  /** 元（字符串）：空串表示交给服务端追加到末尾 */
  sortOrder: string
  /** 课时视频公开直链（COURSE_VIDEO 上传后回填，也可粘贴） */
  videoUrl: string
  freePreview: boolean
}

export function createEmptyChapterForm(): ChapterFormState {
  return { title: '', sortOrder: '', videoUrl: '', freePreview: false }
}

/** 编辑弹窗回填：sortOrder 以服务端整数为准。 */
export function chapterFormFromVO(chapter: ChapterAdminVO): ChapterFormState {
  return {
    title: chapter.title,
    sortOrder: String(chapter.sortOrder ?? 0),
    videoUrl: chapter.videoUrl ?? '',
    freePreview: Boolean(chapter.freePreview)
  }
}

export interface ChapterFormIssue {
  field: keyof ChapterFormState | 'form'
  message: string
}

/** 排序输入解析：空串 → `null`（创建时由服务端追加）；非法（负数/小数/超上限）→ `null` 需区分。 */
export interface ParsedSortOrder {
  /** 是否为合法输入（空串视为合法，value=null） */
  valid: boolean
  value: number | null
}

export function parseChapterSortOrder(raw: string): ParsedSortOrder {
  const text = raw.trim()
  if (!text) {
    return { valid: true, value: null }
  }
  if (!/^\d+$/.test(text)) {
    return { valid: false, value: null }
  }
  const value = Number(text)
  if (!Number.isInteger(value) || value < 0 || value > CHAPTER_SORT_MAX) {
    return { valid: false, value: null }
  }
  return { valid: true, value }
}

/** 表单校验：返回全部问题，空数组表示通过。 */
export function chapterFormIssues(
  form: ChapterFormState,
  options: { requireTitle?: boolean } = {}
): ChapterFormIssue[] {
  const issues: ChapterFormIssue[] = []
  const title = form.title.trim()
  const requireTitle = options.requireTitle ?? true
  if (requireTitle && !title) {
    issues.push({ field: 'title', message: '请填写章节标题' })
  } else if (title.length > CHAPTER_TITLE_MAX) {
    issues.push({ field: 'title', message: `标题不能超过 ${CHAPTER_TITLE_MAX} 个字符` })
  }

  const sortOrder = parseChapterSortOrder(form.sortOrder)
  if (!sortOrder.valid) {
    issues.push({ field: 'sortOrder', message: `排序需为 0–${CHAPTER_SORT_MAX} 的整数` })
  }

  const videoUrl = form.videoUrl.trim()
  if (videoUrl.length > CHAPTER_VIDEO_URL_MAX) {
    issues.push({ field: 'videoUrl', message: `视频地址不能超过 ${CHAPTER_VIDEO_URL_MAX} 个字符` })
  }
  return issues
}

/** 构造新增请求；`freePreview` 显式传布尔值，避免依赖后端默认。 */
export function toChapterCreateRequest(form: ChapterFormState): ChapterCreateRequest {
  const videoUrl = form.videoUrl.trim()
  const sortOrder = parseChapterSortOrder(form.sortOrder)
  return {
    title: form.title.trim(),
    ...(sortOrder.value === null ? {} : { sortOrder: sortOrder.value }),
    ...(videoUrl ? { videoUrl } : {}),
    freePreview: form.freePreview
  }
}

/** 构造更新请求（字段均可选；空视频地址表示清空视频）。 */
export function toChapterUpdateRequest(form: ChapterFormState): ChapterUpdateRequest {
  const sortOrder = parseChapterSortOrder(form.sortOrder)
  return {
    title: form.title.trim(),
    ...(sortOrder.value === null ? {} : { sortOrder: sortOrder.value }),
    // 更新时空串表示清空视频（后端 videoUrl != null 即覆盖），与创建语义区分。
    videoUrl: form.videoUrl.trim(),
    freePreview: form.freePreview
  }
}

export type ChapterMoveDirection = 'up' | 'down'

/**
 * 上移/下移后的全量 chapterIds；越界返回 `null`（不产生请求）。
 *
 * 仅对未删除章节排序（`includeDeleted` 视图禁止排序，由页面禁用按钮兜底）。
 */
export function moveChapterIds(
  chapters: readonly ChapterAdminVO[],
  index: number,
  direction: ChapterMoveDirection
): number[] | null {
  const target = direction === 'up' ? index - 1 : index + 1
  if (index < 0 || index >= chapters.length || target < 0 || target >= chapters.length) {
    return null
  }
  const ids = chapters.map((chapter) => chapter.chapterId)
  const [moved] = ids.splice(index, 1)
  ids.splice(target, 0, moved)
  return ids
}

/** 是否可上移/下移（首/末项与已删除视图不可移动）。 */
export function canMoveChapter(
  chapters: readonly ChapterAdminVO[],
  index: number,
  direction: ChapterMoveDirection
): boolean {
  return !chapters[index]?.deleted && moveChapterIds(chapters, index, direction) !== null
}

/** 删除二次确认错误判定（422/5001「需二次确认」→ force=true 重试）。 */
export { CHAPTER_FORCE_DELETE_MESSAGE, isChapterForceDeleteRequired }
