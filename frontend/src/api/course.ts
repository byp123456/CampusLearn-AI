import { apiRequest, compactParams } from './http'
import type {
  CourseDetail,
  CourseListParams,
  CourseStatusUpdateRequest,
  CourseSummary,
  CreateCourseRequest,
  ManagedCourseListParams,
  PageResult,
  UpdateCourseRequest
} from './types'

/**
 * §4 课程模块（F4/F5 查询 + F8 管理端写操作）。
 *
 * 契约核对（M1 后端已实现）：
 * - 查询/详情：`GET /courses`、`GET /courses/{courseId}`（GUEST+）；
 * - 管理列表：`GET /courses/manage`（TEACHER/OPERATOR/ADMIN，含未上架，D-M1-12 扩展）；
 * - 写操作：`POST /courses`、`PUT /courses/{courseId}`、`PATCH /courses/{courseId}/status`；
 * - 管理员强制下架：`PATCH /admin/courses/{courseId}/status`（ADMIN，二次确认 + 审计）。
 */

/** §4.1 课程列表（COURSE-01，GUEST+）。仅返回上架课程。 */
export function fetchCourses(params: CourseListParams): Promise<PageResult<CourseSummary>> {
  return apiRequest<PageResult<CourseSummary>>({
    url: '/courses',
    method: 'GET',
    params: compactParams({
      page: params.page,
      pageSize: params.pageSize,
      category: params.category,
      major: params.major,
      tags: params.tags,
      difficulty: params.difficulty,
      minPrice: params.minPrice,
      maxPrice: params.maxPrice,
      sort: params.sort,
      keyword: params.keyword
    })
  })
}

/** §4.2 课程详情（COURSE-02，GUEST+）。错误：3001 不存在 / 3002 未上架。 */
export function fetchCourseDetail(courseId: number): Promise<CourseDetail> {
  return apiRequest<CourseDetail>({
    url: `/courses/${courseId}`,
    method: 'GET'
  })
}

/**
 * 课程管理列表（TEACHER/OPERATOR/ADMIN）。
 *
 * 教师仅返回本人课程，OPERATOR/ADMIN 返回全部；含 DRAFT/OFF_SHELF。
 */
export function fetchManagedCourses(params: ManagedCourseListParams): Promise<PageResult<CourseSummary>> {
  return apiRequest<PageResult<CourseSummary>>({
    url: '/courses/manage',
    method: 'GET',
    params: compactParams({
      keyword: params.keyword,
      status: params.status,
      page: params.page,
      pageSize: params.pageSize
    })
  })
}

/** §4.3 创建课程（COURSE-04，TEACHER/OPERATOR/ADMIN）；默认 DRAFT。 */
export function createCourse(payload: CreateCourseRequest): Promise<CourseDetail> {
  return apiRequest<CourseDetail>({
    url: '/courses',
    method: 'POST',
    data: payload
  })
}

/** §4.4 更新课程（COURSE-04）；`version` 乐观锁冲突返回 5001。 */
export function updateCourse(courseId: number, payload: UpdateCourseRequest): Promise<CourseDetail> {
  return apiRequest<CourseDetail>({
    url: `/courses/${courseId}`,
    method: 'PUT',
    data: payload
  })
}

/** §4.5 上下架（COURSE-04）；目标 `OFF_SHELF` 时后端要求 `confirm=true`。 */
export function changeCourseStatus(
  courseId: number,
  payload: CourseStatusUpdateRequest
): Promise<CourseDetail> {
  return apiRequest<CourseDetail>({
    url: `/courses/${courseId}/status`,
    method: 'PATCH',
    data: payload
  })
}

/** §10.4 管理员强制下架（ADMIN-01，ADMIN）；必须 `confirm=true`，后端落审计。 */
export function forceOffShelfCourse(
  courseId: number,
  payload: CourseStatusUpdateRequest
): Promise<CourseDetail> {
  return apiRequest<CourseDetail>({
    url: `/admin/courses/${courseId}/status`,
    method: 'PATCH',
    data: payload
  })
}
