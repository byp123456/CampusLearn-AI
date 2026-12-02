import { apiRequest } from './http'
import type {
  ChapterAdminVO,
  ChapterCreateRequest,
  ChapterReorderRequest,
  ChapterUpdateRequest
} from './types'

/**
 * 教师端章节/课时管理（M1.8，`Implements.md` §19 D-L-12）。
 *
 * 权限：TEACHER 本人课程 / OPERATOR / ADMIN（服务端 403 兜底）。
 * 契约要点：
 * - 删除为**软删除**，学习进度保留；课程已有学习者时首次删除返回 422/5001
 *   「需二次确认」，前端确认后以 `force=true` 重试；
 * - 排序为**全量顺序**（`chapterIds` 必须与课程现有未删除章节一致）；
 * - 视频必须先以 `bizType=COURSE_VIDEO` 上传（mp4/webm，≤100MB）得到公开直链。
 */

/** 章节管理列表（`includeDeleted=true` 时包含软删除项，只读展示）。 */
export function fetchManagedChapters(
  courseId: number,
  includeDeleted = false
): Promise<ChapterAdminVO[]> {
  return apiRequest<ChapterAdminVO[]>({
    url: `/courses/${courseId}/chapters/manage`,
    method: 'GET',
    params: { includeDeleted }
  })
}

/** 新增章节（title 必填；sortOrder 缺省由服务端追加到末尾）。 */
export function createChapter(
  courseId: number,
  payload: ChapterCreateRequest
): Promise<ChapterAdminVO> {
  return apiRequest<ChapterAdminVO>({
    url: `/courses/${courseId}/chapters`,
    method: 'POST',
    data: payload
  })
}

/** 更新章节（可选字段：标题/排序/视频/试看）。 */
export function updateChapter(
  courseId: number,
  chapterId: number,
  payload: ChapterUpdateRequest
): Promise<ChapterAdminVO> {
  return apiRequest<ChapterAdminVO>({
    url: `/courses/${courseId}/chapters/${chapterId}`,
    method: 'PUT',
    data: payload
  })
}

/** 章节排序：`chapterIds` 为全量顺序，服务端按列表重排 `sortOrder`（1..n）。 */
export function reorderChapters(courseId: number, chapterIds: number[]): Promise<void> {
  const payload: ChapterReorderRequest = { chapterIds }
  return apiRequest<void>({
    url: `/courses/${courseId}/chapters/order`,
    method: 'PATCH',
    data: payload
  })
}

/**
 * 软删除章节。
 *
 * @param force 课程已有学习者时首次调用返回 422/5001，二次确认后传 `true` 重试
 */
export function deleteChapter(
  courseId: number,
  chapterId: number,
  force = false
): Promise<void> {
  return apiRequest<void>({
    url: `/courses/${courseId}/chapters/${chapterId}`,
    method: 'DELETE',
    params: { force }
  })
}
