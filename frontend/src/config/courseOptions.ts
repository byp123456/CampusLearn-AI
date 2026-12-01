import type { CourseSort, CourseStatus, Difficulty, Role } from '@/api/types'

/** 难度枚举（契约 §17.3）→ 中文展示。 */
export const DIFFICULTY_LABELS: Readonly<Record<Difficulty, string>> = {
  BEGINNER: '入门',
  INTERMEDIATE: '进阶',
  ADVANCED: '高级'
}

export const DIFFICULTY_OPTIONS: ReadonlyArray<{ value: Difficulty; label: string }> = [
  { value: 'BEGINNER', label: '入门' },
  { value: 'INTERMEDIATE', label: '进阶' },
  { value: 'ADVANCED', label: '高级' }
]

/** 排序白名单（契约 §4.1）。 */
export const SORT_LABELS: Readonly<Record<CourseSort, string>> = {
  hot: '最热',
  new: '最新',
  price_asc: '价格从低到高',
  price_desc: '价格从高到低'
}

export const SORT_OPTIONS: ReadonlyArray<{ value: CourseSort; label: string }> = [
  { value: 'hot', label: '最热' },
  { value: 'new', label: '最新' },
  { value: 'price_asc', label: '价格从低到高' },
  { value: 'price_desc', label: '价格从高到低' }
]

/** 课程上下架状态（契约 §17.2）。 */
export const COURSE_STATUS_META: Readonly<
  Record<CourseStatus, { label: string; tagType: 'success' | 'info' | 'warning' | 'danger' }>
> = {
  DRAFT: { label: '草稿', tagType: 'warning' },
  ON_SHELF: { label: '已上架', tagType: 'success' },
  OFF_SHELF: { label: '已下架', tagType: 'info' }
}

/** 角色展示名（契约 §1.4）。 */
export const ROLE_LABELS: Readonly<Record<Role, string>> = {
  GUEST: '游客',
  STUDENT: '学生',
  TEACHER: '教师',
  OPERATOR: '运营',
  ADMIN: '管理员',
  INTERNAL: '系统'
}
