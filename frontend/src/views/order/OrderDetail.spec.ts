import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import type { OrderDetail } from '@/api/types'
import OrderDetailView from './OrderDetail.vue'

/**
 * F7 订单详情组件冒烟：状态标签、时间线、取消入口；
 * 并验证生产构建（`VITE_APP_ENV` 非 local）不渲染「模拟支付」入口（AC-FE-07）。
 */

const originalAdapter = http.defaults.adapter

const PENDING_ORDER: OrderDetail = {
  orderId: 50001,
  orderNo: 'ORD202611300001',
  userId: 10001,
  courseId: 20001,
  courseSnapshot: { title: 'Java 后端实战', priceCent: 9900 },
  amountCent: 9900,
  status: 'PENDING_PAYMENT',
  expireAt: '2026-11-30T10:30:00+08:00',
  paidAt: null,
  cancelledAt: null,
  cancelReason: null,
  createdAt: '2026-11-30T10:00:00+08:00',
  payment: null,
  timeline: [
    {
      fromStatus: null,
      toStatus: 'PENDING_PAYMENT',
      reason: '创建订单',
      operatorId: null,
      createdAt: '2026-11-30T10:00:00+08:00'
    }
  ]
}

function stubOrder(order: OrderDetail): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
    data: { code: 0, message: 'OK', data: order, traceId: 'trace-ok' },
    status: 200,
    statusText: 'OK',
    headers: {},
    config
  })
}

const Empty = defineComponent({ render: () => h('div') })

function createTestRouter(path: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/orders', name: 'orders', component: Empty },
      { path: '/orders/:id', name: 'order-detail', component: OrderDetailView },
      { path: '/courses/:id', name: 'course-detail', component: Empty },
      { path: '/learning/:courseId', name: 'learning-detail', component: Empty }
    ]
  })
  return router.push(path).then(() => router.isReady().then(() => router))
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
})

describe('OrderDetail 页面（F7）', () => {
  it('待支付订单展示状态、金额、时间线与取消入口', async () => {
    stubOrder(PENDING_ORDER)
    const router = await createTestRouter('/orders/50001')

    const wrapper = mount(OrderDetailView, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('ORD202611300001')
    expect(text).toContain('Java 后端实战')
    expect(text).toContain('待支付')
    expect(text).toContain('¥99.00')
    expect(text).toContain('创建订单 · 待支付')

    const buttons = wrapper.findAll('button').map((button) => button.text())
    expect(buttons).toContain('取消订单')
    // 测试环境 VITE_APP_ENV 非 local：模拟支付入口必须隐藏（生产同构）。
    expect(buttons.some((label) => label.includes('模拟支付'))).toBe(false)

    wrapper.unmount()
  })

  it('已支付订单不提供取消/模拟支付入口', async () => {
    stubOrder({ ...PENDING_ORDER, status: 'PAID', paidAt: '2026-11-30T10:05:00+08:00' })
    const router = await createTestRouter('/orders/50001')

    const wrapper = mount(OrderDetailView, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('已支付')
    expect(text).not.toContain('取消订单')

    wrapper.unmount()
  })

  it('已支付订单提供「去学习」入口：enroll 后跳转学习详情', async () => {
    stubOrder({ ...PENDING_ORDER, status: 'PAID', paidAt: '2026-11-30T10:05:00+08:00' })
    const router = await createTestRouter('/orders/50001')

    const wrapper = mount(OrderDetailView, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()

    const learnButton = wrapper.findAll('button').find((button) => button.text().includes('去学习'))
    expect(learnButton).toBeTruthy()
    await learnButton!.trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('learning-detail')
    expect(router.currentRoute.value.params.courseId).toBe('20001')
    wrapper.unmount()
  })
})

