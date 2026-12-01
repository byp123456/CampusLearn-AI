import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'

import type { CourseSummary } from '@/api/types'
import CourseCard from './CourseCard.vue'

const course: CourseSummary = {
  courseId: 20001,
  title: 'Java 后端实战',
  teacherName: '王老师',
  category: '编程开发',
  major: '计算机科学与技术',
  tags: ['Java', 'Spring Boot', '后端'],
  difficulty: 'INTERMEDIATE',
  priceCent: 9900,
  studentCount: 128,
  status: 'ON_SHELF'
}

async function mountCard(overrides: Partial<CourseSummary> = {}) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { template: '<div />' } },
      { path: '/courses/:id', name: 'course-detail', component: { template: '<div />' } }
    ]
  })
  await router.push('/')
  await router.isReady()

  return mount(CourseCard, {
    props: { course: { ...course, ...overrides } },
    global: { plugins: [router] }
  })
}

describe('CourseCard 课程卡片', () => {
  it('展示课程标题、教师、价格（分转元）、难度与人数', async () => {
    const wrapper = await mountCard()
    const text = wrapper.text()

    expect(text).toContain('Java 后端实战')
    expect(text).toContain('王老师')
    expect(text).toContain('¥99.00')
    expect(text).toContain('进阶')
    expect(text).toContain('128 人在学')
    expect(text).toContain('已上架')
  })

  it('缺少教师与学员数时使用占位文案，不渲染 NaN', async () => {
    const wrapper = await mountCard({ teacherName: null, studentCount: 0, tags: [] })
    const text = wrapper.text()

    expect(text).toContain('讲师待定')
    expect(text).toContain('新课上架')
    expect(text).not.toContain('NaN')
  })
})
