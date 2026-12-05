import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'

import { saveSession } from '@/utils/token'
import MainLayout from './MainLayout.vue'

const Empty = defineComponent({ render: () => h('div') })
let activeWrapper: VueWrapper | null = null

async function mountLayout(): Promise<{ router: Router; trigger: HTMLElement }> {
  saveSession({
    token: 'token-student',
    expiresAt: Date.now() + 600_000,
    user: { userId: 1, nickname: '学生', role: 'STUDENT' }
  })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/learning', name: 'learning', component: Empty },
      { path: '/orders', name: 'orders', component: Empty },
      { path: '/ai', name: 'ai', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
  await router.push('/courses')
  await router.isReady()

  const wrapper = mount(MainLayout, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  activeWrapper = wrapper
  await flushPromises()
  return {
    router,
    trigger: wrapper.find('[data-test="mobile-nav-trigger"]').element as HTMLElement
  }
}

afterEach(() => {
  activeWrapper?.unmount()
  activeWrapper = null
  document.body.innerHTML = ''
  document.body.className = ''
  window.localStorage.clear()
})

describe('MainLayout 移动导航', () => {
  it('打开抽屉时同步 aria-expanded 并锁定背景滚动，关闭后恢复', async () => {
    const { trigger } = await mountLayout()
    expect(trigger.getAttribute('aria-expanded')).toBe('false')

    trigger.focus()
    trigger.click()
    await flushPromises()
    expect(trigger.getAttribute('aria-expanded')).toBe('true')
    expect(document.body.classList.contains('el-popup-parent--hidden')).toBe(true)

    const close = document.querySelector('[data-test="mobile-nav-close"]') as HTMLElement | null
    expect(close).not.toBeNull()
    close?.click()
    await flushPromises()
    await nextTick()
    expect(trigger.getAttribute('aria-expanded')).toBe('false')
    await vi.waitFor(() => {
      expect(document.body.classList.contains('el-popup-parent--hidden')).toBe(false)
    })
    expect(document.activeElement).toBe(trigger)
  })

  it('路由变化后自动关闭抽屉', async () => {
    const { router, trigger } = await mountLayout()
    trigger.click()
    await flushPromises()
    expect(trigger.getAttribute('aria-expanded')).toBe('true')

    await router.push('/learning')
    await flushPromises()
    expect(trigger.getAttribute('aria-expanded')).toBe('false')
  })
})
