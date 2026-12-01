import { apiRequest } from './http'
import type { CourseDocumentVO, CreateCourseDocumentRequest } from './types'

/**
 * 课程预览文档（M1.6，`/api/v1/courses/{courseId}/documents`）。
 *
 * - 列表：公开（未上架课程对游客返回 3002）；
 * - 新增：TEACHER 本人课程 / OPERATOR / ADMIN；文件必须先以 `COURSE_DOC` 上传；
 * - 删除：教师本人 / 管理员；删除后前端刷新列表。
 */

/** 课程预览文档列表（公开；未上架课程 3002）。 */
export function fetchCourseDocuments(courseId: number): Promise<CourseDocumentVO[]> {
  return apiRequest<CourseDocumentVO[]>({
    url: `/courses/${courseId}/documents`,
    method: 'GET'
  })
}

/** 添加课程预览文档：先上传文件，再绑定 `fileId`。 */
export function addCourseDocument(
  courseId: number,
  payload: CreateCourseDocumentRequest
): Promise<CourseDocumentVO> {
  return apiRequest<CourseDocumentVO>({
    url: `/courses/${courseId}/documents`,
    method: 'POST',
    data: payload
  })
}

/** 删除课程预览文档（教师本人 / 管理员）。 */
export function deleteCourseDocument(courseId: number, documentId: number): Promise<void> {
  return apiRequest<void>({
    url: `/courses/${courseId}/documents/${documentId}`,
    method: 'DELETE'
  })
}
