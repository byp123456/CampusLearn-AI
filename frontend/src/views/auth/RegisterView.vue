<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Message, Lock, School, User, UserFilled } from '@element-plus/icons-vue'
import type { FormInstance } from 'element-plus'

import { isApiError } from '@/api/errors'
import type { FieldErrorItem } from '@/api/types'
import { register } from '@/api/auth'
import { notifyError, notifySuccess } from '@/utils/feedback'
import {
  createRegisterRules,
  normalizeInterestTags,
  PASSWORD_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  USERNAME_MAX_LENGTH
} from './authRules'

const route = useRoute()
const router = useRouter()

const formRef = ref<FormInstance>()
const submitting = ref(false)
const serverErrors = ref<FieldErrorItem[]>([])
const traceId = ref('')

const form = reactive({
  username: '',
  email: '',
  nickname: '',
  major: '',
  password: '',
  confirmPassword: '',
  interestTags: [] as string[]
})

const rules = createRegisterRules(() => form.password)

const passwordChecks = [
  { key: 'length', label: `长度 ${PASSWORD_MIN_LENGTH}–${PASSWORD_MAX_LENGTH} 位` },
  { key: 'lower', label: '包含小写字母' },
  { key: 'upper', label: '包含大写字母' },
  { key: 'digit', label: '包含数字' }
] as const

function passwordRulePassed(key: (typeof passwordChecks)[number]['key']): boolean {
  const value = form.password
  switch (key) {
    case 'length':
      return value.length >= PASSWORD_MIN_LENGTH && value.length <= PASSWORD_MAX_LENGTH
    case 'lower':
      return /[a-z]/.test(value)
    case 'upper':
      return /[A-Z]/.test(value)
    case 'digit':
      return /\d/.test(value)
    default:
      return false
  }
}

function redirectTarget(): string {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')) {
    return redirect
  }
  return ''
}

async function handleSubmit(): Promise<void> {
  if (!formRef.value || submitting.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }

  submitting.value = true
  serverErrors.value = []
  traceId.value = ''
  try {
    await register({
      username: form.username.trim(),
      email: form.email.trim(),
      password: form.password,
      nickname: form.nickname.trim() || undefined,
      major: form.major.trim() || undefined,
      interestTags: form.interestTags.length > 0 ? normalizeInterestTags(form.interestTags) : undefined
    })
    notifySuccess('注册成功，请使用新账号登录')
    const query: Record<string, string> = { account: form.username.trim() }
    const redirect = redirectTarget()
    if (redirect) {
      query.redirect = redirect
    }
    await router.replace({ name: 'login', query })
  } catch (error) {
    if (isApiError(error)) {
      serverErrors.value = error.errors ?? []
      traceId.value = error.traceId ?? ''
    }
    notifyError(error, '注册失败，用户名或邮箱可能已被占用')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <section class="auth-intro">
      <router-link class="auth-brand" to="/courses">
        <span class="auth-brand-mark" aria-hidden="true">C</span>
        <span>CampusLearn AI</span>
      </router-link>
      <h2 class="auth-intro-title">建立你的<br />校园学习账号</h2>
      <p class="auth-intro-copy">
        注册后可以浏览课程、开始学习并查看订单。教师与运营账号由管理员分配角色。
      </p>
      <ul class="intro-list">
        <li><span class="intro-dot" aria-hidden="true" />用户名 4–32 位，仅字母、数字与下划线</li>
        <li><span class="intro-dot" aria-hidden="true" />密码 8–64 位，需同时包含大小写字母与数字</li>
        <li><span class="intro-dot" aria-hidden="true" />兴趣标签最多 10 个，可帮助完善推荐</li>
      </ul>
    </section>

    <section class="auth-panel">
      <div class="auth-card is-wide">
        <header class="auth-card-header">
          <h1>创建账号</h1>
          <p>带 <span aria-hidden="true">*</span> 的为必填项，注册成功后跳转登录。</p>
        </header>

        <el-alert
          v-if="serverErrors.length > 0"
          class="auth-error-list"
          type="error"
          :closable="false"
          show-icon
          title="请检查以下字段"
        >
          <ul>
            <li v-for="item in serverErrors" :key="`${item.field}-${item.reason}`">
              {{ item.field }}：{{ item.reason }}
            </li>
          </ul>
        </el-alert>

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          size="large"
          @submit.prevent="handleSubmit"
        >
          <div class="auth-form-grid">
            <el-form-item label="用户名" prop="username">
              <el-input
                v-model="form.username"
                :prefix-icon="User"
                :maxlength="USERNAME_MAX_LENGTH"
                placeholder="4–32 位字母/数字/下划线"
                autocomplete="username"
                show-word-limit
              />
            </el-form-item>
            <el-form-item label="邮箱" prop="email">
              <el-input
                v-model="form.email"
                :prefix-icon="Message"
                placeholder="name@example.com"
                autocomplete="email"
              />
            </el-form-item>
            <el-form-item label="昵称" prop="nickname">
              <el-input v-model="form.nickname" :prefix-icon="UserFilled" placeholder="选填，默认取用户名" maxlength="32" />
            </el-form-item>
            <el-form-item label="专业" prop="major">
              <el-input v-model="form.major" :prefix-icon="School" placeholder="选填，如计算机科学与技术" maxlength="64" />
            </el-form-item>
            <el-form-item label="密码" prop="password">
              <el-input
                v-model="form.password"
                type="password"
                :prefix-icon="Lock"
                placeholder="8–64 位，含大小写字母与数字"
                autocomplete="new-password"
                show-password
              />
            </el-form-item>
            <el-form-item label="确认密码" prop="confirmPassword">
              <el-input
                v-model="form.confirmPassword"
                type="password"
                :prefix-icon="Lock"
                placeholder="再次输入密码"
                autocomplete="new-password"
                show-password
              />
            </el-form-item>
            <el-form-item class="span-2" label="兴趣标签">
              <el-select
                v-model="form.interestTags"
                multiple
                filterable
                allow-create
                default-first-option
                :reserve-keyword="false"
                :max-collapse-tags="5"
                placeholder="输入后回车添加，最多 10 个"
                style="width: 100%"
              />
            </el-form-item>
          </div>

          <div class="auth-hints">
            <span
              v-for="check in passwordChecks"
              :key="check.key"
              :class="{ passed: passwordRulePassed(check.key) }"
            >
              {{ passwordRulePassed(check.key) ? '✓' : '○' }} {{ check.label }}
            </span>
          </div>

          <el-button class="auth-submit" type="primary" native-type="submit" :loading="submitting">
            创建账号
          </el-button>
        </el-form>

        <p v-if="traceId" class="trace-hint">traceId：<code>{{ traceId }}</code></p>

        <p class="auth-switch">
          已有账号？
          <router-link to="/login">返回登录</router-link>
        </p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.auth-hints {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.auth-hints span {
  color: var(--cl-muted);
}

.auth-hints span.passed {
  color: var(--cl-success);
  font-weight: 500;
}

@media (max-width: 560px) {
  .auth-hints {
    grid-template-columns: 1fr;
  }
}
</style>
