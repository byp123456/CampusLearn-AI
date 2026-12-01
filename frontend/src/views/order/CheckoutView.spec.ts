import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import Checkout from './Checkout.vue'

/**
 * F6 下单页组件冒烟：真实挂载 + 路由 + Pinia，仅桩掉 HTTP 适配器。
 * 验证页面可渲染、金额分转元、幂等键为 UUID v4（AC-FE-06）。
 */

const originalAdapter = http.defaults.adapter

function stubCourseDetail(): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
    data: {
      code: 0,
      message: 'OK',
      data: {
        courseId: 20001,
        title: 'Java 后端实战',
        teacherName: '张老师',
        category: '编程开发',
        major: '计算机科学与技术',
        difficulty: 'INTERMEDIATE',
        priceCent: 9900,
        studentCount: 12,
        status: 'ON_SHELF',
        description: '从 0 到 1 掌握 Spring Boot'
      },
      traceId: 'trace-ok'
    },
    status: 200,
    statusText: 'OK',
    headers: {},
    config
  })
}

const Empty = defineComponent({ render: () => h('div') })

function createTestRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/checkout/:courseId', name: 'checkout', component: Checkout },
      { path: '/orders', name: 'orders', component: Empty },
      { path: '/orders/:id', name: 'order-detail', component: Empty },
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/courses/:id', name: 'course-detail', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
})

describe('Checkout 页面（F6）', () => {
  it('渲染课程快照与金额，并生成 UUID v4 幂等键', async () => {
    stubCourseDetail()
    const router = createTestRouter()
    await router.push('/checkout/20001')
    await router.isReady()

    const wrapper = mount(Checkout, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('确认订单')
    expect(text).toContain('Java 后端实战')
    expect(text).toContain('¥99.00')
    expect(text).toContain('应付金额')

    const key = wrapper.find('[data-test="idempotency-key"]').text()
    expect(key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i)

    wrapper.unmount()
  })
})
