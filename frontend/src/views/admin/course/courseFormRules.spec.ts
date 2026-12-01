import { describe, expect, it } from 'vitest'

import type { CourseDetail } from '@/api/types'
import {
  buildCourseStatusRequest,
  courseFormFromDetail,
  courseFormIssues,
  courseFormVersion,
  COURSE_FORM_RULES,
  COURSE_PRICE_MAX_CENT,
  courseStatusActions,
  courseStatusConfirmSpec,
  createEmptyCourseForm,
  normalizeCourseTags,
  toCreateCoursePayload,
  toUpdateCoursePayload,
  type CourseFormState
} from './courseFormRules'

function validForm(overrides: Partial<CourseFormState> = {}): CourseFormState {
  return {
    ...createEmptyCourseForm(),
    title: 'Java 后端实战',
    category: '编程开发',
    difficulty: 'INTERMEDIATE',
    priceYuan: '99',
    ...overrides
  }
}

function detail(overrides: Partial<CourseDetail> = {}): CourseDetail {
  return {
    courseId: 20001,
    title: 'Java 后端实战',
    category: '编程开发',
    difficulty: 'INTERMEDIATE',
    priceCent: 9900,
    studentCount: 12,
    status: 'ON_SHELF',
    description: '从 0 到 1',
    tags: ['Java', '后端'],
    ...overrides
  }
}

describe('课程表单校验（F8 / §4.3/§4.4）', () => {
  it('空表单报出必填项', () => {
    const issues = courseFormIssues(createEmptyCourseForm())
    const fields = issues.map((item) => item.field)
    expect(fields).toContain('title')
    expect(fields).toContain('category')
    expect(fields).toContain('difficulty')
    expect(fields).toContain('priceYuan')
  })

  it('标题 2–128、分类/专业/简介/封面长度上限', () => {
    expect(courseFormIssues(validForm({ title: 'a' }))[0].message).toContain('2–128')
    expect(courseFormIssues(validForm({ title: 'a'.repeat(129) }))[0].message).toContain('2–128')
    expect(courseFormIssues(validForm({ category: 'x'.repeat(33) })).map((i) => i.field)).toContain('category')
    expect(courseFormIssues(validForm({ major: 'x'.repeat(65) })).map((i) => i.field)).toContain('major')
    expect(courseFormIssues(validForm({ description: 'x'.repeat(2001) })).map((i) => i.field)).toContain(
      'description'
    )
    expect(courseFormIssues(validForm({ coverUrl: 'x'.repeat(513) })).map((i) => i.field)).toContain('coverUrl')
  })

  it('价格：格式、上限 10_000_000 分', () => {
    expect(COURSE_PRICE_MAX_CENT).toBe(10_000_000)
    expect(courseFormIssues(validForm({ priceYuan: '1.234' }))[0].message).toContain('两位小数')
    expect(courseFormIssues(validForm({ priceYuan: '100000.01' }))[0].message).toContain('100,000')
    expect(courseFormIssues(validForm({ priceYuan: '0' }))).toEqual([])
  })

  it('封面地址需 http(s) 或站内路径', () => {
    expect(courseFormIssues(validForm({ coverUrl: 'ftp://cdn/x.png' })).map((i) => i.field)).toContain('coverUrl')
    expect(courseFormIssues(validForm({ coverUrl: 'https://cdn.example.com/x.png' }))).toEqual([])
    expect(courseFormIssues(validForm({ coverUrl: '/assets/x.png' }))).toEqual([])
  })

  it('标签：最多 10 个、每个 ≤16 字', () => {
    expect(
      courseFormIssues(validForm({ tags: Array.from({ length: 11 }, (_, index) => `tag${index}`) })).map(
        (i) => i.field
      )
    ).toContain('tags')
    expect(courseFormIssues(validForm({ tags: ['x'.repeat(17)] })).map((i) => i.field)).toContain('tags')
    expect(courseFormIssues(validForm({ tags: ['Java', '后端'] }))).toEqual([])
  })

  it('标签归一：去空白/空项/大小写不敏感去重', () => {
    expect(normalizeCourseTags([' Java ', 'java', '', '  ', '后端'])).toEqual(['Java', '后端'])
  })

  it('Element Plus 规则与契约字段一致', () => {
    expect(Object.keys(COURSE_FORM_RULES)).toEqual(
      expect.arrayContaining(['title', 'category', 'difficulty', 'priceYuan', 'description', 'coverUrl', 'major', 'tags'])
    )
    const titleRules = COURSE_FORM_RULES.title
    const firstRule = Array.isArray(titleRules) ? titleRules[0] : titleRules
    expect(firstRule).toMatchObject({ required: true })
  })
})

describe('课程表单载荷与回填', () => {
  it('创建载荷：元→分、标签归一、空字段不提交', () => {
    const payload = toCreateCoursePayload(
      validForm({ priceYuan: '99.5', tags: [' Java ', 'java'], description: '   ', coverUrl: '' })
    )
    expect(payload).toMatchObject({
      title: 'Java 后端实战',
      category: '编程开发',
      difficulty: 'INTERMEDIATE',
      priceCent: 9950,
      tags: ['Java'],
      status: 'DRAFT'
    })
    expect(payload.description).toBeUndefined()
    expect(payload.coverUrl).toBeUndefined()
  })

  it('更新载荷携带乐观锁 version，且不包含 status（状态走专用接口）', () => {
    const payload = toUpdateCoursePayload(validForm(), 3)
    expect(payload.version).toBe(3)
    expect(payload.status).toBeUndefined()
  })

  it('详情回填：价格分→元、状态收敛为 DRAFT/ON_SHELF', () => {
    const form = courseFormFromDetail(detail({ status: 'OFF_SHELF', priceCent: 123456 }))
    expect(form.priceYuan).toBe('1234.56')
    expect(form.status).toBe('DRAFT')
    expect(form.tags).toEqual(['Java', '后端'])
    expect(courseFormFromDetail(detail({ priceCent: 0 })).priceYuan).toBe('0.00')
  })

  it('version 缺省按 0 兜底（后端详情 VO 暂未返回 version）', () => {
    expect(courseFormVersion(detail())).toBe(0)
    expect(courseFormVersion(detail({ version: 4 }))).toBe(4)
    expect(courseFormVersion(detail({ version: -1 }))).toBe(0)
    expect(courseFormVersion(null)).toBe(0)
  })
})

describe('课程上下架动作（§4.5/§10.4）', () => {
  it('DRAFT/OFF_SHELF 只能上架；ON_SHELF 按角色选择接口', () => {
    expect(courseStatusActions('DRAFT', 'TEACHER').map((a) => a.key)).toEqual(['on-shelf'])
    expect(courseStatusActions('OFF_SHELF', 'OPERATOR').map((a) => a.key)).toEqual(['on-shelf'])
    const adminAction = courseStatusActions('ON_SHELF', 'ADMIN')
    expect(adminAction).toHaveLength(1)
    expect(adminAction[0]).toMatchObject({ key: 'force-off-shelf', endpoint: 'admin', danger: true })
    const teacherAction = courseStatusActions('ON_SHELF', 'TEACHER')
    expect(teacherAction[0]).toMatchObject({ key: 'off-shelf', endpoint: 'course', requireReason: true })
    expect(courseStatusActions(undefined, 'ADMIN')).toEqual([])
  })

  it('下架类动作需要原因，二次确认文案包含课程信息', () => {
    const action = courseStatusActions('ON_SHELF', 'TEACHER')[0]
    const spec = courseStatusConfirmSpec(action, { courseId: 20001, title: 'Java 后端实战' })
    expect(spec.requireReason).toBe(true)
    expect(spec.message).toContain('Java 后端实战')
    expect(spec.message).toContain('20001')
    expect(spec.confirmText).toBe('确认下架')

    const onShelfSpec = courseStatusConfirmSpec(courseStatusActions('DRAFT', 'TEACHER')[0], {
      courseId: 1,
      title: 'Demo'
    })
    expect(onShelfSpec.requireReason).toBe(false)
    expect(onShelfSpec.danger).toBe(false)
  })

  it('状态请求恒带 confirm=true，原因去空白', () => {
    const action = courseStatusActions('ON_SHELF', 'ADMIN')[0]
    expect(buildCourseStatusRequest(action, ' 课程内容违规 ')).toEqual({
      status: 'OFF_SHELF',
      reason: '课程内容违规',
      confirm: true
    })
    expect(buildCourseStatusRequest(action, '')).toEqual({
      status: 'OFF_SHELF',
      reason: undefined,
      confirm: true
    })
  })
})
