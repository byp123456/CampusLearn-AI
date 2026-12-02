import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import CourseSalesCard from './CourseSalesCard.vue'

/**
 * M1.8 管理端「销售与学习」卡片测试：
 *
 * - `GET /courses/{id}/sales/stats` → 已支付订单/销售额（分→元）/退款数渲染；
 * - 「学生学习进度」入口跳转 `/admin/courses/:courseId/students`；
 * - 接口失败 → 可重试空态，不阻塞课程编辑。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const STATS = {
  courseId: 20001,
  paidOrderCount: 128,
  paidAmountCent: 12_672_000,
  refundedOrderCount: 3
}

interface RecordedRequest {
  url?: string
  method?: string
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function stubApi(mode: 'success' | 'error'): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    requests.push({ url: config.url, method: (config.method ?? 'get').toLowerCase() })
    if (config.url === '/courses/20001/sales/stats') {
      if (mode === 'success') {
        return { data: ok(STATS), status: 200, statusText: 'OK', headers: {}, config }
      }
      throw Object.assign(new Error('Request failed'), {
        isAxiosError: true,
        config,
        response: {
          status: 403,
          statusText: '',
          data: { code: 2002, message: '只能查看本人课程的销售数据', data: null, traceId: 'trace-2002' },
          headers: {},
          config
        }
      })
    }
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: {
        status: 404,
        statusText: '',
        data: { code: 3001, message: '资源不存在', data: null, traceId: 'trace-404' },
        headers: {},
        config
      }
    })
  }
  return requests
}

async function mountCard(mode: 'success' | 'error') {
  const requests = stubApi(mode)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/courses/:id/edit', name: 'admin-course-edit', component: Empty },
      {
        path: '/admin/courses/:courseId/students',
        name: 'admin-course-students',
        component: Empty
      }
    ]
  })
  await router.push('/admin/courses/20001/edit')
  await router.isReady()
  const wrapper = mount(CourseSalesCard, {
    props: { courseId: 20001, courseTitle: 'Java 后端实战' },
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  return { wrapper, router, requests }
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
})

describe('销售与学习卡片（M1.8）', () => {
  it('渲染已支付订单/销售额/退款数，并提供学习进度入口', async () => {
    const { wrapper, router, requests } = await mountCard('success')

    expect(requests[0].url).toBe('/courses/20001/sales/stats')
    const stats = wrapper.find('[data-test="sales-stats"]')
    expect(stats.exists()).toBe(true)
    const text = stats.text()
    expect(text).toContain('已支付订单')
    expect(text).toContain('128')
    expect(text).toContain('销售额')
    expect(text).toContain('¥126,720.00')
    expect(text).toContain('退款订单')
    expect(text).toContain('3')

    await wrapper.find('[data-test="sales-students-entry"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('admin-course-students')
    expect(router.currentRoute.value.params.courseId).toBe('20001')

    wrapper.unmount()
  })

  it('接口失败（403/2002）→ 可重试空态，不阻塞课程编辑', async () => {
    const { wrapper } = await mountCard('error')

    expect(wrapper.text()).toContain('销售统计加载失败')
    expect(wrapper.text()).toContain('只能查看本人课程的销售数据')
    expect(wrapper.findAll('button').some((button) => button.text() === '重新加载')).toBe(true)
    expect(wrapper.find('[data-test="sales-overview-button"]').exists()).toBe(true)

    wrapper.unmount()
  })
})
