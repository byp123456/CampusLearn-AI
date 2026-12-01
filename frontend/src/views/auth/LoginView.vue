<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Lock, User } from '@element-plus/icons-vue'
import type { FormInstance } from 'element-plus'

import { landingPathForRole } from '@/config/roles'
import { useAuthStore } from '@/stores/auth'
import { notifyError, notifySuccess } from '@/utils/feedback'
import { loginRules } from './authRules'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const formRef = ref<FormInstance>()
const submitting = ref(false)
const form = reactive({ account: '', password: '' })

/** 只接受站内绝对路径，避免开放重定向。 */
const redirectTarget = computed(() => {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')) {
    return redirect
  }
  return ''
})

const registerTarget = computed(() =>
  redirectTarget.value ? { name: 'register', query: { redirect: redirectTarget.value } } : { name: 'register' }
)

watch(
  () => route.query.account,
  (value) => {
    if (typeof value === 'string' && value && !form.account) {
      form.account = value
    }
  },
  { immediate: true }
)

async function handleSubmit(): Promise<void> {
  if (!formRef.value || submitting.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  try {
    await auth.login({ account: form.account.trim(), password: form.password })
    notifySuccess('登录成功')
    await router.replace(redirectTarget.value || landingPathForRole(auth.role))
  } catch (error) {
    // 2001 账号或密码错误 / 2003 冻结 / 6001 限流 均以后端 message 展示
    notifyError(error, '登录失败，请稍后重试')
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
      <h1 class="auth-intro-title">把 AI 变成你的<br />第二学习搭子</h1>
      <p class="auth-intro-copy">
        浏览校园课程、跟踪学习进度；AI 答疑与个性化推荐将在 M2 接入。
      </p>
      <ul class="intro-list">
        <li><span class="intro-dot" aria-hidden="true" />课程筛选、排序与分页，一次找对方向</li>
        <li><span class="intro-dot" aria-hidden="true" />课程详情含章节与教师信息，购买前先看清内容</li>
        <li><span class="intro-dot" aria-hidden="true" />登录后可进入下单与学习流程（F6/F7 陆续开放）</li>
      </ul>
    </section>

    <section class="auth-panel">
      <div class="auth-card">
        <header class="auth-card-header">
          <h1>欢迎回来</h1>
          <p>登录 CampusLearn AI，继续你的学习路径。</p>
        </header>

        <el-form
          ref="formRef"
          :model="form"
          :rules="loginRules"
          label-position="top"
          size="large"
          @submit.prevent="handleSubmit"
        >
          <el-form-item label="用户名 / 邮箱" prop="account">
            <el-input
              v-model="form.account"
              :prefix-icon="User"
              placeholder="请输入用户名或邮箱"
              autocomplete="username"
              clearable
            />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input
              v-model="form.password"
              type="password"
              :prefix-icon="Lock"
              placeholder="请输入密码"
              autocomplete="current-password"
              show-password
            />
          </el-form-item>

          <el-button class="auth-submit" type="primary" native-type="submit" :loading="submitting">
            登录
          </el-button>
        </el-form>

        <p class="auth-switch">
          还没有账号？
          <router-link :to="registerTarget">立即注册</router-link>
        </p>
      </div>
    </section>
  </div>
</template>
