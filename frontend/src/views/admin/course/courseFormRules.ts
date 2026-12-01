import type { FormRules } from 'element-plus'

import type {
  CourseDetail,
  CourseStatus,
  CourseStatusUpdateRequest,
  CreateCourseRequest,
  Difficulty,
  Role,
  UpdateCourseRequest
} from '@/api/types'
import { DIFFICULTY_OPTIONS } from '@/config/courseOptions'
import { centToYuanPlain, yuanToCent } from '@/utils/money'

/**
 * 管理端课程表单规则与载荷构造（F8）。
 *
 * 规则镜像后端 `CourseCreateRequest`/`CourseUpdateRequest`（Implements.md §4.3/§4.4）：
 * title 2–128、category ≤32 且必填、difficulty 枚举、priceCent 0–10_000_000、
 * description ≤2000、coverUrl ≤512、major ≤64、tags ≤10 个且每个 ≤16。
 */

export const COURSE_TITLE_MIN = 2
export const COURSE_TITLE_MAX = 128
export const COURSE_DESCRIPTION_MAX = 2000
export const COURSE_COVER_MAX = 512
export const COURSE_CATEGORY_MAX = 32
export const COURSE_MAJOR_MAX = 64
export const COURSE_TAG_MAX_COUNT = 10
export const COURSE_TAG_MAX_LENGTH = 16
export const COURSE_PRICE_MAX_CENT = 10_000_000

/** 创建时仅允许 DRAFT/ON_SHELF（§4.3）。 */
export type CourseCreateStatus = Extract<CourseStatus, 'DRAFT' | 'ON_SHELF'>

export interface CourseFormState {
  title: string
  description: string
  coverUrl: string
  category: string
  major: string
  tags: string[]
  difficulty: Difficulty | ''
  /** 元（字符串），提交前换算为整数分 */
  priceYuan: string
  status: CourseCreateStatus
}

export function createEmptyCourseForm(): CourseFormState {
  return {
    title: '',
    description: '',
    coverUrl: '',
    category: '',
    major: '',
    tags: [],
    difficulty: '',
    priceYuan: '',
    status: 'DRAFT'
  }
}

/** 标签归一：去空白、去空项、大小写不敏感去重（保持首次出现的大小写），并截断到上限。 */
export function normalizeCourseTags(tags: readonly string[]): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const tag of tags) {
    const text = (tag ?? '').trim()
    if (!text) {
      continue
    }
    const key = text.toLowerCase()
    if (seen.has(key)) {
      continue
    }
    seen.add(key)
    result.push(text)
  }
  return result
}

export interface CourseFormIssue {
  field: keyof CourseFormState
  message: string
}

/** 表单校验（提交前统一调用）：返回全部问题，空数组表示通过。 */
export function courseFormIssues(form: CourseFormState): CourseFormIssue[] {
  const issues: CourseFormIssue[] = []
  const title = form.title.trim()
  if (!title) {
    issues.push({ field: 'title', message: '请填写课程标题' })
  } else if (title.length < COURSE_TITLE_MIN || title.length > COURSE_TITLE_MAX) {
    issues.push({ field: 'title', message: `标题长度应为 ${COURSE_TITLE_MIN}–${COURSE_TITLE_MAX} 个字符` })
  }

  const category = form.category.trim()
  if (!category) {
    issues.push({ field: 'category', message: '请填写课程分类' })
  } else if (category.length > COURSE_CATEGORY_MAX) {
    issues.push({ field: 'category', message: `分类不能超过 ${COURSE_CATEGORY_MAX} 个字符` })
  }

  if (!form.difficulty) {
    issues.push({ field: 'difficulty', message: '请选择难度' })
  }

  const priceRaw = form.priceYuan.trim()
  if (!priceRaw) {
    issues.push({ field: 'priceYuan', message: '请填写课程价格' })
  } else {
    const cent = yuanToCent(priceRaw)
    if (cent === null) {
      issues.push({ field: 'priceYuan', message: '价格格式不正确，最多两位小数' })
    } else if (cent > COURSE_PRICE_MAX_CENT) {
      issues.push({ field: 'priceYuan', message: '价格不能超过 ¥100,000.00' })
    }
  }

  if (form.description.length > COURSE_DESCRIPTION_MAX) {
    issues.push({ field: 'description', message: `简介不能超过 ${COURSE_DESCRIPTION_MAX} 个字符` })
  }

  const cover = form.coverUrl.trim()
  if (cover.length > COURSE_COVER_MAX) {
    issues.push({ field: 'coverUrl', message: `封面地址不能超过 ${COURSE_COVER_MAX} 个字符` })
  } else if (cover && !/^(https?:\/\/|\/)/.test(cover)) {
    issues.push({ field: 'coverUrl', message: '封面地址需以 http(s):// 或 / 开头' })
  }

  if (form.major.trim().length > COURSE_MAJOR_MAX) {
    issues.push({ field: 'major', message: `专业不能超过 ${COURSE_MAJOR_MAX} 个字符` })
  }

  const tags = normalizeCourseTags(form.tags)
  if (tags.length > COURSE_TAG_MAX_COUNT) {
    issues.push({ field: 'tags', message: `标签最多 ${COURSE_TAG_MAX_COUNT} 个` })
  }
  if (tags.some((tag) => tag.length > COURSE_TAG_MAX_LENGTH)) {
    issues.push({ field: 'tags', message: `每个标签不超过 ${COURSE_TAG_MAX_LENGTH} 个字符` })
  }

  return issues
}

/** Element Plus 表单规则（与 {@link courseFormIssues} 同源约束，便于即时提示）。 */
export const COURSE_FORM_RULES: FormRules = {
  title: [
    { required: true, message: '请输入课程标题', trigger: 'blur' },
    {
      min: COURSE_TITLE_MIN,
      max: COURSE_TITLE_MAX,
      message: `标题长度应为 ${COURSE_TITLE_MIN}–${COURSE_TITLE_MAX} 个字符`,
      trigger: 'blur'
    }
  ],
  category: [
    { required: true, message: '请输入课程分类', trigger: 'blur' },
    { max: COURSE_CATEGORY_MAX, message: `分类不能超过 ${COURSE_CATEGORY_MAX} 个字符`, trigger: 'blur' }
  ],
  difficulty: [{ required: true, message: '请选择难度', trigger: 'change' }],
  priceYuan: [
    { required: true, message: '请输入课程价格（元）', trigger: 'blur' },
    { pattern: /^\d+(\.\d{1,2})?$/, message: '价格格式不正确，最多两位小数', trigger: 'blur' }
  ],
  description: [
    { max: COURSE_DESCRIPTION_MAX, message: `简介不能超过 ${COURSE_DESCRIPTION_MAX} 个字符`, trigger: 'blur' }
  ],
  coverUrl: [{ max: COURSE_COVER_MAX, message: `封面地址不能超过 ${COURSE_COVER_MAX} 个字符`, trigger: 'blur' }],
  major: [{ max: COURSE_MAJOR_MAX, message: `专业不能超过 ${COURSE_MAJOR_MAX} 个字符`, trigger: 'blur' }],
  tags: [
    {
      type: 'array',
      max: COURSE_TAG_MAX_COUNT,
      message: `标签最多 ${COURSE_TAG_MAX_COUNT} 个`,
      trigger: 'change'
    }
  ]
}

/** 难度下拉项（与课程列表一致）。 */
export const COURSE_DIFFICULTY_OPTIONS = DIFFICULTY_OPTIONS

/** 表单 → 创建请求（空字段不提交，标签归一）。 */
export function toCreateCoursePayload(form: CourseFormState): CreateCourseRequest {
  const priceCent = yuanToCent(form.priceYuan) ?? 0
  const tags = normalizeCourseTags(form.tags)
  return {
    title: form.title.trim(),
    description: form.description.trim() || undefined,
    coverUrl: form.coverUrl.trim() || undefined,
    category: form.category.trim(),
    major: form.major.trim() || undefined,
    tags: tags.length > 0 ? tags : undefined,
    difficulty: (form.difficulty || 'BEGINNER') as Difficulty,
    priceCent,
    status: form.status
  }
}

/** 表单 → 更新请求（携带乐观锁 version；不含 status，状态变更走 §4.5 专用接口）。 */
export function toUpdateCoursePayload(form: CourseFormState, version: number): UpdateCourseRequest {
  const base = toCreateCoursePayload(form)
  return {
    title: base.title,
    description: base.description,
    coverUrl: base.coverUrl,
    category: base.category,
    major: base.major,
    tags: base.tags,
    difficulty: base.difficulty,
    priceCent: base.priceCent,
    version
  }
}

/** 详情 → 表单回填。 */
export function courseFormFromDetail(detail: CourseDetail): CourseFormState {
  const status: CourseCreateStatus = detail.status === 'ON_SHELF' ? 'ON_SHELF' : 'DRAFT'
  return {
    title: detail.title ?? '',
    description: detail.description ?? '',
    coverUrl: detail.coverUrl ?? '',
    category: detail.category ?? '',
    major: detail.major ?? '',
    tags: normalizeCourseTags(detail.tags ?? []),
    difficulty: detail.difficulty ?? '',
    priceYuan: Number.isFinite(detail.priceCent) ? centToYuanPlain(detail.priceCent) : '',
    status
  }
}

/**
 * 详情中的乐观锁版本。
 *
 * 后端 `CourseDetailVO` 暂未返回 `version`（M1 遗留），按 0 兜底；
 * 若冲突由服务端返回 5001，页面提示刷新。
 */
export function courseFormVersion(detail: CourseDetail | null | undefined): number {
  return detail && typeof detail.version === 'number' && detail.version >= 0 ? detail.version : 0
}

// ---------------------------------------------------------------------------
// 上下架动作
// ---------------------------------------------------------------------------

export interface CourseStatusAction {
  key: 'on-shelf' | 'off-shelf' | 'force-off-shelf'
  label: string
  target: CourseStatus
  /** `course` = `PATCH /courses/{id}/status`；`admin` = `PATCH /admin/courses/{id}/status` */
  endpoint: 'course' | 'admin'
  /** 目标 OFF_SHELF 时后端要求 `confirm=true`，且需要填写原因 */
  requireReason: boolean
  danger: boolean
  description: string
}

const ON_SHELF_ACTION: CourseStatusAction = {
  key: 'on-shelf',
  label: '上架',
  target: 'ON_SHELF',
  endpoint: 'course',
  requireReason: false,
  danger: false,
  description: '上架后课程进入课程中心，可被下单与检索'
}

/**
 * 按课程当前状态与角色给出状态动作（§4.5/§10.4 + §17.2 状态机）。
 *
 * - DRAFT/OFF_SHELF → 上架；
 * - ON_SHELF → 下架（ADMIN 走管理端强制下架接口，TEACHER/OPERATOR 走课程接口）；
 * - 状态机不允许 DRAFT → OFF_SHELF，因此不提供该动作。
 */
export function courseStatusActions(status: CourseStatus | string | null | undefined, role: Role): CourseStatusAction[] {
  if (status === 'DRAFT' || status === 'OFF_SHELF') {
    return [ON_SHELF_ACTION]
  }
  if (status === 'ON_SHELF') {
    if (role === 'ADMIN') {
      return [
        {
          key: 'force-off-shelf',
          label: '强制下架',
          target: 'OFF_SHELF',
          endpoint: 'admin',
          requireReason: true,
          danger: true,
          description: '管理端强制下架：立即停止售卖并触发知识库检索同步（§17.4）'
        }
      ]
    }
    return [
      {
        key: 'off-shelf',
        label: '下架',
        target: 'OFF_SHELF',
        endpoint: 'course',
        requireReason: true,
        danger: true,
        description: '下架后课程不再出售，已购学生不受影响'
      }
    ]
  }
  return []
}

export interface CourseStatusConfirmSpec {
  title: string
  message: string
  confirmText: string
  requireReason: boolean
  danger: boolean
}

/** 上下架 / 强制下架二次确认文案。 */
export function courseStatusConfirmSpec(
  action: CourseStatusAction,
  course: { courseId: number; title: string }
): CourseStatusConfirmSpec {
  const messageByKey: Record<CourseStatusAction['key'], string> = {
    'on-shelf': `确认上架课程「${course.title}」（ID ${course.courseId}）？上架后学生可浏览并下单。`,
    'off-shelf': `确认下架课程「${course.title}」（ID ${course.courseId}）？下架后不再出售，已购学生不受影响。`,
    'force-off-shelf': `确认强制下架课程「${course.title}」（ID ${course.courseId}）？该操作将写入审计日志。`
  }
  return {
    title: `${action.label}确认`,
    message: messageByKey[action.key],
    confirmText: `确认${action.label}`,
    requireReason: action.requireReason,
    danger: action.danger
  }
}

/** 组装状态变更请求：后端 `confirm` 为 `@NotNull`，此处恒为 true。 */
export function buildCourseStatusRequest(
  action: CourseStatusAction,
  reason: string
): CourseStatusUpdateRequest {
  const trimmed = (reason ?? '').trim()
  return {
    status: action.target,
    reason: trimmed ? trimmed.slice(0, 200) : undefined,
    confirm: true
  }
}
