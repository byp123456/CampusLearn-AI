import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import AdminAuditLog from './audit/AdminAuditLog.vue'
import AdminCourseList from './course/AdminCourseList.vue'
import AdminOrderList from './order/AdminOrderList.vue'
import AdminUserList from './user/AdminUserList.vue'

/**
 * F8/F9 管理端页面组件冒烟：真实挂载（路由 + Pinia + ADMIN 会话），仅桩 HTTP。
 * 覆盖列表渲染、状态动作可见性与审计「未就绪」降级（AC-FE-10）。
 */

const originalAdapter = http.defaults.adapter

const Empty = defineComponent({ render: () => h('div') })

function makeRouter(path: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/courses', name: 'admin-courses', component: AdminCourseList },
      { path: '/admin/courses/new', name: 'admin-course-new', component: Empty },
      { path: '/admin/courses/:id/edit', name: 'admin-course-edit', component: Empty },
      { path: '/admin/users', name: 'admin-users', component: AdminUserList },
      { path: '/admin/orders', name: 'admin-orders', component: AdminOrderList },
      { path: '/admin/audit', name: 'admin-audit', component: AdminAuditLog },
      { path: '/orders/:id', name: 'order-detail', component: Empty }
    ]
  })
  return router.push(path).then(() => router.isReady().then(() => router))
}

function respondWith(data: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
    data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
    status: 200,
    statusText: 'OK',
    headers: {},
    config
  })
}

function failWith(status: number, code: number): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: {
        status,
        statusText: '',
        data: { code, message: '资源不存在', data: null, traceId: 'trace-404' },
        headers: {},
        config
      }
    })
  }
}

beforeEach(() => {
  window.localStorage.clear()
  saveSession({
    token: 'token-admin',
    expiresAt: Date.now() + 600_000,
    user: { userId: 1, nickname: 'Admin', role: 'ADMIN' }
  })
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('AdminCourseList（F8）', () => {
  it('渲染全部状态课程，并按角色提供强制下架动作', async () => {
    respondWith({
      records: [
        {
          courseId: 20001,
          title: 'Java 后端实战',
          teacherName: '张老师',
          category: '编程开发',
          major: '计算机科学与技术',
          tags: ['Java'],
          difficulty: 'INTERMEDIATE',
          priceCent: 9900,
          studentCount: 12,
          status: 'ON_SHELF'
        }
      ],
      page: 1,
      pageSize: 10,
      total: 1,
      totalPages: 1
    })

    const router = await makeRouter('/admin/courses')
    const wrapper = mount(AdminCourseList, { global: { plugins: [createPinia(), router] }, attachTo: document.body })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('课程管理')
    expect(text).toContain('Java 后端实战')
    expect(text).toContain('已上架')
    expect(text).toContain('¥99.00')

    const buttons = wrapper.findAll('button').map((button) => button.text())
    expect(buttons).toContain('编辑')
    expect(buttons).toContain('强制下架')

    wrapper.unmount()
  })
})

describe('AdminUserList（F9）', () => {
  it('渲染用户并给出冻结/注销动作', async () => {
    respondWith({
      records: [
        {
          userId: 10002,
          username: 'alice',
          nickname: 'Alice',
          role: 'STUDENT',
          status: 'ACTIVE',
          email: 'al***@example.com',
          phone: '138****0000',
          major: '计算机科学与技术',
          updatedAt: '2026-11-30T10:00:00+08:00'
        }
      ],
      page: 1,
      pageSize: 10,
      total: 1,
      totalPages: 1
    })

    const router = await makeRouter('/admin/users')
    const wrapper = mount(AdminUserList, { global: { plugins: [createPinia(), router] }, attachTo: document.body })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('用户管理')
    expect(text).toContain('Alice')
    expect(text).toContain('正常')

    const buttons = wrapper.findAll('button').map((button) => button.text())
    expect(buttons).toContain('冻结')
    expect(buttons).toContain('注销')
    expect(buttons).toContain('改角色')

    wrapper.unmount()
  })

  it('不能修改自己的角色：当前账号的「改角色」按钮禁用（M1.6）', async () => {
    respondWith({
      records: [
        {
          userId: 1,
          username: 'admin',
          nickname: 'Admin',
          role: 'ADMIN',
          status: 'ACTIVE',
          email: 'ad***@example.com',
          phone: '138****0001',
          major: null,
          updatedAt: '2026-11-30T10:00:00+08:00'
        },
        {
          userId: 10002,
          username: 'bob',
          nickname: 'Bob',
          role: 'STUDENT',
          status: 'ACTIVE',
          email: 'bo***@example.com',
          phone: '138****0002',
          major: null,
          updatedAt: '2026-11-30T10:00:00+08:00'
        }
      ],
      page: 1,
      pageSize: 10,
      total: 2,
      totalPages: 1
    })

    const router = await makeRouter('/admin/users')
    const wrapper = mount(AdminUserList, { global: { plugins: [createPinia(), router] }, attachTo: document.body })
    await flushPromises()

    const selfButton = wrapper.find('[data-test="role-edit-1"]')
    const otherButton = wrapper.find('[data-test="role-edit-10002"]')
    expect(selfButton.exists()).toBe(true)
    expect(otherButton.exists()).toBe(true)
    expect(selfButton.attributes('disabled')).toBeDefined()
    expect(otherButton.attributes('disabled')).toBeUndefined()

    wrapper.unmount()
  })
})

describe('AdminOrderList（F9）', () => {
  it('渲染订单并对已支付订单提供退款入口', async () => {
    respondWith({
      records: [
        {
          orderId: 50001,
          orderNo: 'ORD202611300001',
          courseId: 20001,
          courseTitle: 'Java 后端实战',
          amountCent: 9900,
          status: 'PAID',
          createdAt: '2026-11-30T10:00:00+08:00'
        }
      ],
      page: 1,
      pageSize: 10,
      total: 1,
      totalPages: 1
    })

    const router = await makeRouter('/admin/orders')
    const wrapper = mount(AdminOrderList, { global: { plugins: [createPinia(), router] }, attachTo: document.body })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('订单管理')
    expect(text).toContain('ORD202611300001')
    expect(text).toContain('已支付')

    const buttons = wrapper.findAll('button').map((button) => button.text())
    expect(buttons).toContain('退款')

    wrapper.unmount()
  })
})

describe('AdminAuditLog（F9，接口未就绪降级）', () => {
  it('接口 404 → 展示未就绪说明与空态，不伪造数据', async () => {
    failWith(404, 3001)

    const router = await makeRouter('/admin/audit')
    const wrapper = mount(AdminAuditLog, { global: { plugins: [createPinia(), router] }, attachTo: document.body })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('审计日志')
    expect(text).toContain('接口尚未就绪')
    expect(text).toContain('审计日志接口未就绪，暂无数据')

    wrapper.unmount()
  })
})
