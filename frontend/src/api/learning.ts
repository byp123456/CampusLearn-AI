import { apiRequest, compactParams } from './http'
import type {
  ContinueLearningItem,
  CourseDocumentVO,
  CourseLearningOverview,
  LearningCourseDetail,
  LearningCourseListParams,
  LearningCourseSummary,
  LearningEnrollment,
  LearningProgressRequest,
  LearningProgressResult,
  LearningRecord,
  LearningRecordListParams,
  PageResult,
  StudentProgress,
  StudentProgressListParams
} from './types'

/**
 * M1.7 学习模块 API（`Implements.md` §19 / `docs/openapi/learning-v1.2-draft.yaml`）。
 *
 * 契约要点：
 * - 统一响应 `{code,message,data,traceId}`，由 `http.ts` 解包 + 归一为 `ApiError`；
 * - 学习数据**仅本人可见**，token 由请求拦截器统一注入；
 * - 选课/进度/记录均**服务端幂等**，前端不需要 `Idempotency-Key`；
 * - 进度上报限流 120 次/分钟 → 429/6001（带 `Retry-After`），前端另做 30s 节流提示。
 */

/** §19.2 选课/开通学习（LEARN-01，幂等；未购买/无资格 → 3003）。 */
export function enrollCourse(courseId: number): Promise<LearningEnrollment> {
  return apiRequest<LearningEnrollment>({
    url: `/learning/courses/${courseId}/enroll`,
    method: 'POST'
  })
}

/** §19.3 我的学习列表（LEARN-05；`status=ALL` 等同于不传）。 */
export function fetchLearningCourses(
  params: LearningCourseListParams
): Promise<PageResult<LearningCourseSummary>> {
  return apiRequest<PageResult<LearningCourseSummary>>({
    url: '/learning/courses',
    method: 'GET',
    params: compactParams({
      page: params.page,
      pageSize: params.pageSize,
      status: params.status === 'ALL' ? undefined : params.status
    })
  })
}

/** §19.4 学习详情（章节 + 逐章进度；未开通 → 3003）。 */
export function fetchLearningCourseDetail(courseId: number): Promise<LearningCourseDetail> {
  return apiRequest<LearningCourseDetail>({
    url: `/learning/courses/${courseId}`,
    method: 'GET'
  })
}

/**
 * §19.5 上报章节进度（LEARN-02，幂等核心）。
 *
 * 服务端以「唯一索引 + 单调合并」保证只前进不后退：重复/乱序上报返回合并后的最新状态；
 * 写放大由服务端 30s 合并窗口 + 限流兜底，前端只做提示与节流，不伪造成功。
 */
export function reportChapterProgress(
  courseId: number,
  chapterId: number,
  payload: LearningProgressRequest
): Promise<LearningProgressResult> {
  return apiRequest<LearningProgressResult>({
    url: `/learning/courses/${courseId}/chapters/${chapterId}/progress`,
    method: 'PUT',
    data: payload
  })
}

/** §19.6 学习记录分页（LEARN-03；仅本人该课程）。 */
export function fetchLearningRecords(
  courseId: number,
  params: LearningRecordListParams
): Promise<PageResult<LearningRecord>> {
  return apiRequest<PageResult<LearningRecord>>({
    url: `/learning/courses/${courseId}/records`,
    method: 'GET',
    params: compactParams({
      page: params.page,
      pageSize: params.pageSize,
      recordType: params.recordType
    })
  })
}

/** §19.7 继续学习（P1；无学习记录时 `data: null`）。 */
export function fetchContinueLearning(): Promise<ContinueLearningItem | null> {
  return apiRequest<ContinueLearningItem | null>({
    url: '/learning/continue',
    method: 'GET'
  })
}

/** §19.8 课程学习概览（P1；TEACHER 本人课程 / OPERATOR / ADMIN，越权 → 2002）。 */
export function fetchCourseLearningOverview(courseId: number): Promise<CourseLearningOverview> {
  return apiRequest<CourseLearningOverview>({
    url: `/courses/${courseId}/learning/overview`,
    method: 'GET'
  })
}

/**
 * M1.8 学生学习进度列表（`GET /courses/{courseId}/learning/students`）。
 *
 * 权限：TEACHER 本人课程 / OPERATOR / ADMIN（越权 2002）。只读聚合视图，
 * 用于教师端查看课程学习者的进度/完成章节/最近学习时间；`status=ALL` 等同于不传。
 */
export function fetchCourseStudentProgress(
  courseId: number,
  params: StudentProgressListParams
): Promise<PageResult<StudentProgress>> {
  return apiRequest<PageResult<StudentProgress>>({
    url: `/courses/${courseId}/learning/students`,
    method: 'GET',
    params: compactParams({
      status: params.status === 'ALL' ? undefined : params.status,
      page: params.page,
      pageSize: params.pageSize
    })
  })
}

/**
 * M1.8 已开通课程的完整文档列表（`GET /learning/courses/{courseId}/documents`）。
 *
 * 学习模块权益校验：仅已开通学习（免费课已 enroll / 已支付）可查看**全部**文档
 * （含非试看）；未开通 → 403/3003。公开 `GET /courses/{id}/documents` 只返回试看文档。
 */
export function fetchLearningCourseDocuments(courseId: number): Promise<CourseDocumentVO[]> {
  return apiRequest<CourseDocumentVO[]>({
    url: `/learning/courses/${courseId}/documents`,
    method: 'GET'
  })
}
