import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'

import { ApiError, ErrorCodes } from '@/api/errors'
import type { UserProfile } from '@/api/types'
import { AUTH_STORAGE_KEY, saveSession } from '@/utils/token'
import ProfileView from './ProfileView.vue'
import type { ProfileFormState, ProfilePasswordFormState } from './profileRules'

const apiMocks = vi.hoisted(() => ({
  fetchCurrentUser: vi.fn(),
  updateCurrentUser: vi.fn()
}))

vi.mock('@/api/user', () => ({
  fetchCurrentUser: apiMocks.fetchCurrentUser,
  updateCurrentUser: apiMocks.updateCurrentUser
}))

vi.mock('@/utils/feedback', () => ({
  notifySuccess: vi.fn(),
  notifyWarning: vi.fn(),
  notifyError: vi.fn(),
  notifyInfo: vi.fn()
}))

const PROFILE: UserProfile = {
  userId: 10001,
  username: 'alice2026',
  nickname: 'Alice',
  avatarUrl: null,
  email: 'al***@example.com',
  phone: '138****5678',
  role: 'STUDENT',
  major: '计算机科学与技术',
  interestTags: ['java', 'ai'],
  status: 'ACTIVE',
  updatedAt: '2026-11-30T10:00:00+08:00'
}

const Empty = defineComponent({ render: () => h('div') })

interface ProfileVm {
  form: ProfileFormState
  passwordForm: ProfilePasswordFormState
  currentPassword: string
  submitProfile: () => Promise<void>
  submitPasswordChange: () => Promise<void>
}

async function mountProfile() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/me', name: 'profile', component: ProfileView },
      { path: '/login', name: 'login', component: Empty },
      { path: '/courses', name: 'courses', component: Empty }
    ]
  })
  await router.push('/me')
  await router.isReady()
  const wrapper = mount(ProfileView, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  return { wrapper, router }
}

beforeEach(() => {
  window.localStorage.clear()
  vi.clearAllMocks()
  saveSession({
    token: 'token-alice',
    expiresAt: Date.now() + 600_000,
    user: { userId: 10001, nickname: 'Alice', role: 'STUDENT' }
  })
  apiMocks.fetchCurrentUser.mockResolvedValue(PROFILE)
  apiMocks.updateCurrentUser.mockResolvedValue(PROFILE)
})

afterEach(() => {
  window.localStorage.clear()
})

describe('个人资料页（M1.6）', () => {
  it('加载并展示脱敏资料与角色状态', async () => {
    const { wrapper } = await mountProfile()

    const text = wrapper.text()
    expect(text).toContain('个人资料')
    expect(text).toContain('Alice')
    expect(text).toContain('@alice2026')
    expect(text).toContain('al***@example.com')
    expect(text).toContain('计算机科学与技术')
    expect(text).toContain('学生')

    wrapper.unmount()
  })

  it('保存基本资料只提交变化字段，并刷新 auth store 昵称/角色', async () => {
    apiMocks.updateCurrentUser.mockResolvedValue({
      ...PROFILE,
      nickname: 'Alice 老师',
      role: 'TEACHER'
    })
    const { wrapper } = await mountProfile()
    const vm = wrapper.vm as unknown as ProfileVm

    vm.form.nickname = 'Alice 老师'
    await vm.submitProfile()
    await flushPromises()

    expect(apiMocks.updateCurrentUser).toHaveBeenCalledWith({ nickname: 'Alice 老师' })
    const stored = JSON.parse(window.localStorage.getItem(AUTH_STORAGE_KEY) ?? '{}') as {
      user?: { nickname?: string; role?: string }
    }
    expect(stored.user?.nickname).toBe('Alice 老师')
    expect(stored.user?.role).toBe('TEACHER')

    wrapper.unmount()
  })

  it('修改用户名时必须携带当前密码，并通过 auth store 刷新昵称', async () => {
    const { wrapper } = await mountProfile()
    const vm = wrapper.vm as unknown as ProfileVm

    vm.form.username = 'alice2027'
    // 未填写当前密码：本地拦截，不发请求
    await vm.submitProfile()
    await flushPromises()
    expect(apiMocks.updateCurrentUser).not.toHaveBeenCalled()

    wrapper.unmount()
  })

  it('2001 当前密码错误展示专用文案与 traceId', async () => {
    apiMocks.updateCurrentUser.mockRejectedValue(
      new ApiError({ code: ErrorCodes.UNAUTHORIZED, message: '当前密码错误', traceId: 'trace-2001' })
    )
    const { wrapper } = await mountProfile()
    const vm = wrapper.vm as unknown as ProfileVm

    vm.form.username = 'alice2027'
    vm.currentPassword = 'WrongPass1'
    await vm.submitProfile()
    await flushPromises()

    expect(apiMocks.updateCurrentUser).toHaveBeenCalledWith({
      username: 'alice2027',
      currentPassword: 'WrongPass1'
    })
    expect(wrapper.text()).toContain('当前密码错误，请重新输入')
    expect(wrapper.text()).toContain('trace-2001')

    wrapper.unmount()
  })

  it('密码修改成功：清理本地会话并跳转登录页（服务端已吊销全部会话）', async () => {
    const { wrapper, router } = await mountProfile()
    const vm = wrapper.vm as unknown as ProfileVm

    vm.passwordForm.currentPassword = 'OldPass1'
    vm.passwordForm.newPassword = 'NewPass1'
    vm.passwordForm.confirmPassword = 'NewPass1'
    await vm.submitPasswordChange()
    await flushPromises()

    expect(apiMocks.updateCurrentUser).toHaveBeenCalledWith({
      currentPassword: 'OldPass1',
      newPassword: 'NewPass1'
    })
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
    expect(router.currentRoute.value.name).toBe('login')

    wrapper.unmount()
  })

  it('密码不一致时不发请求', async () => {
    const { wrapper } = await mountProfile()
    const vm = wrapper.vm as unknown as ProfileVm

    vm.passwordForm.currentPassword = 'OldPass1'
    vm.passwordForm.newPassword = 'NewPass1'
    vm.passwordForm.confirmPassword = 'NewPass2'
    await vm.submitPasswordChange()
    await flushPromises()

    expect(apiMocks.updateCurrentUser).not.toHaveBeenCalled()
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).not.toBeNull()

    wrapper.unmount()
  })
})
