<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Lock, Message, Refresh, School, User } from '@element-plus/icons-vue'
import type { FormInstance } from 'element-plus'

import { isApiError } from '@/api/errors'
import type { UserProfile } from '@/api/types'
import { fetchCurrentUser, updateCurrentUser } from '@/api/user'
import FileUpload from '@/components/FileUpload.vue'
import { ROLE_LABELS } from '@/config/courseOptions'
import { USER_STATUS_META } from '@/config/orderOptions'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifyInfo, notifySuccess, notifyWarning } from '@/utils/feedback'
import {
  buildPasswordUpdateRequest,
  buildProfileUpdateRequest,
  createPasswordRules,
  createProfileForm,
  createProfilePasswordForm,
  describeProfileError,
  passwordFormIssues,
  PROFILE_FORM_RULES,
  PROFILE_USERNAME_HINT,
  profileFormIssues,
  profileHasChanges,
  profileNeedsCurrentPassword,
  type ProfileErrorInfo,
  type ProfileFormState,
  type ProfilePasswordFormState
} from './profileRules'

/**
 * 个人资料页（`/me`，需登录）。
 *
 * - 基础资料：头像（AVATAR 上传）、昵称、用户名、邮箱、专业、兴趣标签；
 *   修改用户名/邮箱必须验证当前密码（后端 2001），邮箱脱敏不可回填；
 * - 密码修改独立卡片：成功后服务端吊销全部会话，前端清 session 并跳登录；
 * - 保存成功用返回的 VO 刷新 auth store（昵称/角色即时生效）。
 */

const auth = useAuthStore()
const router = useRouter()

const profile = ref<UserProfile | null>(null)
const loading = ref(true)
const loadError = ref('')
const loadTraceId = ref('')

const profileFormRef = ref<FormInstance>()
const form = reactive<ProfileFormState>({
  nickname: '',
  username: '',
  email: '',
  major: '',
  interestTags: [],
  avatarUrl: ''
})
const currentPassword = ref('')
const savingProfile = ref(false)
const profileError = ref<ProfileErrorInfo | null>(null)

const passwordFormRef = ref<FormInstance>()
const passwordForm = reactive<ProfilePasswordFormState>(createProfilePasswordForm())
const savingPassword = ref(false)
const passwordError = ref<ProfileErrorInfo | null>(null)

const passwordRules = createPasswordRules(() => passwordForm.newPassword)

const needsCurrentPassword = computed(() =>
  profile.value ? profileNeedsCurrentPassword(form, profile.value) : false
)
const canSaveProfile = computed(
  () => Boolean(profile.value) && profileHasChanges(form, profile.value as UserProfile)
)
const avatarInitial = computed(() => {
  const source = form.nickname.trim() || profile.value?.username || 'U'
  return source.slice(0, 1).toUpperCase()
})
const roleLabel = computed(() => (profile.value ? (ROLE_LABELS[profile.value.role] ?? profile.value.role) : '—'))
const statusMeta = computed(() =>
  profile.value ? (USER_STATUS_META[profile.value.status] ?? { label: profile.value.status, tagType: 'info' as const }) : null
)
const updatedAt = computed(() => formatDateTime(profile.value?.updatedAt))
const maskedEmail = computed(() => profile.value?.email || '未绑定')
const maskedPhone = computed(() => profile.value?.phone || '未绑定')

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const data = await fetchCurrentUser()
    profile.value = data
    Object.assign(form, createProfileForm(data))
    currentPassword.value = ''
    profileError.value = null
    passwordError.value = null
    auth.applyProfile(data)
  } catch (error) {
    profile.value = null
    const info = describeProfileError(error)
    loadError.value = info.text
    loadTraceId.value = info.traceId || (isApiError(error) ? (error.traceId ?? '') : '')
  } finally {
    loading.value = false
  }
}

function resetProfile(): void {
  if (!profile.value) {
    return
  }
  Object.assign(form, createProfileForm(profile.value))
  currentPassword.value = ''
  profileError.value = null
  profileFormRef.value?.clearValidate()
  notifyInfo('表单已还原为服务端最新资料')
}

async function submitProfile(): Promise<void> {
  if (!profile.value || savingProfile.value) {
    return
  }
  const issues = profileFormIssues(form)
  if (issues.length > 0) {
    notifyWarning(issues[0])
    return
  }
  const valid = await profileFormRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (!profileHasChanges(form, profile.value)) {
    notifyInfo('资料没有变化，无需保存')
    return
  }
  if (profileNeedsCurrentPassword(form, profile.value) && !currentPassword.value) {
    notifyWarning('修改用户名或邮箱需要输入当前密码')
    return
  }

  savingProfile.value = true
  profileError.value = null
  try {
    const request = buildProfileUpdateRequest(form, profile.value, currentPassword.value)
    if (!request) {
      notifyWarning('请检查表单后重试')
      return
    }
    const updated = await updateCurrentUser(request)
    profile.value = updated
    Object.assign(form, createProfileForm(updated))
    currentPassword.value = ''
    profileFormRef.value?.clearValidate()
    auth.applyProfile(updated)
    notifySuccess('资料已保存')
  } catch (error) {
    profileError.value = describeProfileError(error)
    notifyError(error, '资料保存失败')
  } finally {
    savingProfile.value = false
  }
}

async function submitPasswordChange(): Promise<void> {
  if (savingPassword.value) {
    return
  }
  const issues = passwordFormIssues(passwordForm)
  if (issues.length > 0) {
    notifyWarning(issues[0])
    return
  }
  const valid = await passwordFormRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  const request = buildPasswordUpdateRequest(passwordForm)
  if (!request) {
    notifyWarning('请检查密码表单后重试')
    return
  }

  savingPassword.value = true
  passwordError.value = null
  try {
    await updateCurrentUser(request)
    // 服务端在响应前已吊销全部会话：不能再调用 /auth/logout（旧 token 已失效）。
    auth.clear()
    Object.assign(passwordForm, createProfilePasswordForm())
    notifySuccess('密码已修改，请使用新密码重新登录')
    await router.replace({ name: 'login' })
  } catch (error) {
    passwordError.value = describeProfileError(error)
    notifyError(error, '密码修改失败')
  } finally {
    savingPassword.value = false
  }
}

defineExpose({ form, passwordForm, currentPassword, submitProfile, submitPasswordChange, profile })

void load()
</script>

<template>
  <div class="page profile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">个人资料</h1>
        <p class="page-subtitle">
          维护头像、昵称与联系方式；用户名/邮箱变更需验证当前密码，密码修改后所有设备将退出登录。
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新资料</el-button>
    </div>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="10" />
    </div>

    <el-result
      v-else-if="loadError || !profile"
      class="state-panel surface"
      icon="warning"
      title="资料加载失败"
      :sub-title="loadError || '无法获取当前用户资料'"
    >
      <template #extra>
        <p v-if="loadTraceId" class="trace-hint">traceId：<code>{{ loadTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <div v-else class="profile-layout">
      <section class="surface profile-card">
        <header class="card-header">
          <h2 class="card-title">基础资料</h2>
          <p class="card-subtitle muted">带 <span class="required">*</span> 的为必填；头像上传后需点击「保存资料」。</p>
        </header>

        <div class="avatar-row">
          <FileUpload
            v-model="form.avatarUrl"
            biz-type="AVATAR"
            variant="avatar"
            :max-size-mb="5"
            hint="支持 jpg/jpeg/png/webp/gif，≤5MB；建议正方形图片"
          />
        </div>

        <el-alert
          v-if="needsCurrentPassword"
          class="credential-alert"
          type="warning"
          :closable="false"
          show-icon
          title="你正在修改用户名或邮箱"
          description="出于账号安全，需要输入当前密码后才能保存（错误将返回 2001）。"
        />

        <el-form
          ref="profileFormRef"
          :model="form"
          :rules="PROFILE_FORM_RULES"
          label-position="top"
          class="profile-form"
          @submit.prevent="submitProfile"
        >
          <div class="form-grid">
            <el-form-item label="昵称" prop="nickname">
              <el-input
                v-model="form.nickname"
                :prefix-icon="User"
                maxlength="32"
                show-word-limit
                placeholder="展示在课程与订单中"
              />
            </el-form-item>

            <el-form-item label="用户名" prop="username">
              <el-input
                v-model="form.username"
                :prefix-icon="User"
                maxlength="32"
                show-word-limit
                :placeholder="PROFILE_USERNAME_HINT"
              />
              <p class="field-hint muted">登录账号，全局唯一；修改后需使用新用户名登录。</p>
            </el-form-item>

            <el-form-item label="邮箱" prop="email">
              <el-input
                v-model="form.email"
                :prefix-icon="Message"
                maxlength="128"
                type="email"
                autocomplete="email"
                placeholder="留空表示不修改"
              />
              <p class="field-hint muted">当前邮箱（脱敏）：{{ maskedEmail }}</p>
            </el-form-item>

            <el-form-item label="专业" prop="major">
              <el-input
                v-model="form.major"
                :prefix-icon="School"
                maxlength="64"
                placeholder="如：计算机科学与技术（选填）"
              />
            </el-form-item>

            <el-form-item class="span-2" label="兴趣标签" prop="interestTags">
              <el-select
                v-model="form.interestTags"
                multiple
                filterable
                allow-create
                default-first-option
                :reserve-keyword="false"
                :max-collapse-tags="5"
                placeholder="输入后回车添加，最多 10 个，每个 ≤16 字"
                class="full-width"
              />
              <p class="field-hint muted">用于后续个性化推荐（M3）；后端统一归一为小写并去重。</p>
            </el-form-item>

            <el-form-item v-if="needsCurrentPassword" class="span-2" label="当前密码">
              <el-input
                v-model="currentPassword"
                type="password"
                :prefix-icon="Lock"
                show-password
                autocomplete="current-password"
                placeholder="修改用户名/邮箱必须验证当前密码"
              />
            </el-form-item>
          </div>

          <el-alert
            v-if="profileError"
            class="form-error"
            type="error"
            :closable="false"
            show-icon
            :title="profileError.text"
          >
            <ul v-if="profileError.fieldErrors.length > 0" class="field-errors">
              <li v-for="item in profileError.fieldErrors" :key="`${item.field}-${item.reason}`">
                {{ item.field }}：{{ item.reason }}
              </li>
            </ul>
            <p v-if="profileError.traceId" class="trace-hint">
              traceId：<code>{{ profileError.traceId }}</code>
            </p>
          </el-alert>

          <div class="form-actions">
            <el-button
              type="primary"
              native-type="submit"
              :loading="savingProfile"
              :disabled="!canSaveProfile"
            >
              保存资料
            </el-button>
            <el-button @click="resetProfile">重置</el-button>
            <span class="muted form-note">错误码：2001 当前密码错误 · 4001 用户名/邮箱重复 · 5001 并发冲突。</span>
          </div>
        </el-form>
      </section>

      <aside class="profile-side">
        <section class="surface summary-card">
          <div class="summary-head">
            <el-avatar :size="56" :src="profile.avatarUrl || undefined" class="summary-avatar">
              {{ avatarInitial }}
            </el-avatar>
            <div class="summary-ident">
              <h2>{{ profile.nickname || profile.username }}</h2>
              <p class="muted">@{{ profile.username }}</p>
            </div>
          </div>

          <div class="summary-tags">
            <el-tag size="small" effect="plain">{{ roleLabel }}</el-tag>
            <el-tag v-if="statusMeta" size="small" :type="statusMeta.tagType" effect="plain">
              {{ statusMeta.label }}
            </el-tag>
            <el-tag size="small" type="info" effect="plain">ID {{ profile.userId }}</el-tag>
          </div>

          <dl class="summary-list">
            <div>
              <dt>邮箱</dt>
              <dd>{{ maskedEmail }}</dd>
            </div>
            <div>
              <dt>手机号</dt>
              <dd>{{ maskedPhone }}</dd>
            </div>
            <div>
              <dt>专业</dt>
              <dd>{{ profile.major || '未填写' }}</dd>
            </div>
            <div>
              <dt>兴趣标签</dt>
              <dd>
                <template v-if="(profile.interestTags ?? []).length > 0">
                  {{ (profile.interestTags ?? []).join(' · ') }}
                </template>
                <template v-else>未填写</template>
              </dd>
            </div>
            <div>
              <dt>更新时间</dt>
              <dd>{{ updatedAt }}</dd>
            </div>
          </dl>
          <p class="muted summary-note">敏感字段（邮箱/手机号）由后端脱敏后返回，前端不保存明文。</p>
        </section>

        <section class="surface password-card">
          <header class="card-header">
            <h2 class="card-title">修改密码</h2>
            <p class="card-subtitle muted">修改成功后服务端吊销全部会话，需要重新登录。</p>
          </header>

          <el-form
            ref="passwordFormRef"
            :model="passwordForm"
            :rules="passwordRules"
            label-position="top"
            class="password-form"
            @submit.prevent="submitPasswordChange"
          >
            <el-form-item label="当前密码" prop="currentPassword">
              <el-input
                v-model="passwordForm.currentPassword"
                type="password"
                :prefix-icon="Lock"
                show-password
                autocomplete="current-password"
                placeholder="请输入当前登录密码"
              />
            </el-form-item>

            <el-form-item label="新密码" prop="newPassword">
              <el-input
                v-model="passwordForm.newPassword"
                type="password"
                :prefix-icon="Lock"
                show-password
                autocomplete="new-password"
                placeholder="8–64 位，含大小写字母与数字"
              />
            </el-form-item>

            <el-form-item label="确认新密码" prop="confirmPassword">
              <el-input
                v-model="passwordForm.confirmPassword"
                type="password"
                :prefix-icon="Lock"
                show-password
                autocomplete="new-password"
                placeholder="再次输入新密码"
              />
            </el-form-item>

            <el-alert
              v-if="passwordError"
              class="form-error"
              type="error"
              :closable="false"
              show-icon
              :title="passwordError.text"
            >
              <p v-if="passwordError.traceId" class="trace-hint">
                traceId：<code>{{ passwordError.traceId }}</code>
              </p>
            </el-alert>

            <el-button
              class="password-submit"
              type="primary"
              native-type="submit"
              :loading="savingPassword"
            >
              修改密码并重新登录
            </el-button>
          </el-form>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.profile-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.state-panel {
  padding: 24px;
}

.profile-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.profile-card,
.summary-card,
.password-card {
  padding: 22px 24px;
}

.card-header {
  margin-bottom: 14px;
}

.card-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.card-subtitle {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.7;
}

.required {
  color: #dc2626;
}

.avatar-row {
  padding: 14px 16px;
  border: 1px solid var(--cl-border);
  border-radius: 12px;
  background: #f8fafc;
}

.credential-alert {
  margin: 14px 0 0;
}

.profile-form {
  margin-top: 8px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 18px;
}

.span-2 {
  grid-column: 1 / -1;
}

.full-width {
  width: 100%;
}

.field-hint {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.6;
}

.form-error {
  margin: 4px 0 12px;
}

.field-errors {
  display: grid;
  gap: 2px;
  margin-top: 4px;
  font-size: 12px;
}

.form-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px dashed var(--cl-border);
}

.form-note {
  font-size: 12px;
}

.profile-side {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.summary-head {
  display: flex;
  align-items: center;
  gap: 14px;
}

.summary-avatar {
  flex: 0 0 auto;
  background: linear-gradient(135deg, var(--cl-primary), var(--cl-accent));
  color: #fff;
  font-size: 20px;
  font-weight: 700;
}

.summary-ident h2 {
  color: var(--cl-ink);
  font-size: 18px;
  font-weight: 700;
}

.summary-ident p {
  font-size: 12px;
}

.summary-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
}

.summary-list {
  display: grid;
  gap: 9px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed var(--cl-border);
}

.summary-list > div {
  display: grid;
  grid-template-columns: 76px minmax(0, 1fr);
  gap: 8px;
  font-size: 13px;
}

.summary-list dt {
  color: var(--cl-muted);
}

.summary-list dd {
  margin: 0;
  overflow-wrap: anywhere;
  color: var(--cl-text);
}

.summary-note {
  margin-top: 14px;
  font-size: 12px;
  line-height: 1.7;
}

.password-submit {
  width: 100%;
  margin-top: 4px;
}

@media (max-width: 1000px) {
  .profile-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .form-grid {
    grid-template-columns: 1fr;
  }

  .span-2 {
    grid-column: auto;
  }
}
</style>
