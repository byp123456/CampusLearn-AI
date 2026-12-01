<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'

import { fetchAdminUsers, updateUserRole, updateUserStatus } from '@/api/admin'
import { ApiError, toUserMessage } from '@/api/errors'
import type { AdminUserSummary, AssignableRole, PageResult, Role, UserStatus } from '@/api/types'
import { ROLE_LABELS } from '@/config/courseOptions'
import { ROLE_OPTIONS, USER_STATUS_META, USER_STATUS_OPTIONS } from '@/config/orderOptions'
import { useAuthStore } from '@/stores/auth'
import { confirmAction } from '@/utils/confirm'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import {
  ASSIGNABLE_ROLE_OPTIONS,
  buildUserRoleRequest,
  buildUserStatusRequest,
  canChangeUserRole,
  roleChangeIssue,
  userStatusActions,
  userStatusConfirmSpec,
  type AdminUserStatusAction
} from '../adminRules'

/**
 * F9 管理端用户列表（`/admin/users`，ADMIN）。
 *
 * 冻结/解冻/注销均二次确认（`confirm: true`），冻结与注销需填写原因并立即吊销会话。
 * 不允许对当前登录账号自身执行状态变更或角色变更（后端 403/2002）。
 * M1.6 新增角色修改弹窗：目标角色 + 原因 + 显式确认，成功后刷新列表。
 */

const auth = useAuthStore()

const filters = reactive<{ keyword: string; role: Role | ''; status: UserStatus | '' }>({
  keyword: '',
  role: '',
  status: ''
})
const result = ref<PageResult<AdminUserSummary> | null>(null)
const page = ref(1)
const pageSize = ref(10)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')
const busyId = ref<number | null>(null)

/** 角色修改弹窗（M1.6）。 */
const roleDialogVisible = ref(false)
const roleTarget = ref<AdminUserSummary | null>(null)
const roleForm = reactive<{ role: AssignableRole | ''; reason: string; confirmed: boolean }>({
  role: '',
  reason: '',
  confirmed: false
})
const roleSubmitting = ref(false)
const roleError = ref('')
const roleTraceId = ref('')

const users = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && users.value.length === 0)
const maxPage = computed(() => maxPageFor(pageSize.value))

async function load(): Promise<void> {
  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    result.value = await fetchAdminUsers({
      keyword: filters.keyword.trim() || undefined,
      role: filters.role || undefined,
      status: filters.status || undefined,
      page: page.value,
      pageSize: pageSize.value
    })
  } catch (error) {
    result.value = null
    errorText.value = toUserMessage(error)
    errorTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    loading.value = false
  }
}

function applyFilters(): void {
  page.value = 1
  void load()
}

function resetFilters(): void {
  filters.keyword = ''
  filters.role = ''
  filters.status = ''
  page.value = 1
  void load()
}

function handlePageChange(next: number): void {
  if (next > maxPage.value) {
    notifyWarning(`按每页 ${pageSize.value} 条计算，最多可查看第 ${maxPage.value} 页`)
    return
  }
  page.value = next
  void load()
}

function handleSizeChange(size: number): void {
  pageSize.value = size
  page.value = 1
  void load()
}

function statusMeta(status: string) {
  return USER_STATUS_META[status as UserStatus] ?? { label: status, tagType: 'info' as const, hint: '' }
}

function roleLabel(role: string): string {
  return ROLE_LABELS[role as Role] ?? role
}

function isSelf(row: AdminUserSummary): boolean {
  return auth.user?.userId === row.userId
}

function canEditRole(row: AdminUserSummary): boolean {
  return canChangeUserRole(row.userId, auth.user?.userId)
}

function openRoleDialog(row: AdminUserSummary): void {
  if (!canEditRole(row)) {
    notifyWarning('不能修改当前登录账号的角色（后端 403/2002）')
    return
  }
  roleTarget.value = row
  roleForm.role = ASSIGNABLE_ROLE_OPTIONS.some((item) => item.value === row.role)
    ? (row.role as AssignableRole)
    : ''
  roleForm.reason = ''
  roleForm.confirmed = false
  roleError.value = ''
  roleTraceId.value = ''
  roleDialogVisible.value = true
}

async function submitRoleChange(): Promise<void> {
  const target = roleTarget.value
  if (!target || roleSubmitting.value) {
    return
  }
  if (!canEditRole(target)) {
    roleError.value = '不能修改自己的角色（后端会返回 403/2002）'
    return
  }
  if (!roleForm.role) {
    notifyWarning('请选择目标角色')
    return
  }
  const issue = roleChangeIssue(target.role, roleForm.role)
  if (issue) {
    notifyWarning(issue)
    return
  }
  if (!roleForm.confirmed) {
    notifyWarning('请先勾选确认：角色变更会立即吊销该用户全部会话')
    return
  }

  roleSubmitting.value = true
  roleError.value = ''
  roleTraceId.value = ''
  const targetRole = roleForm.role
  try {
    await updateUserRole(target.userId, buildUserRoleRequest(targetRole, roleForm.reason))
    notifySuccess(`用户「${target.nickname || target.username}」角色已更新为「${roleLabel(targetRole)}」`)
    roleDialogVisible.value = false
    await load()
  } catch (error) {
    const apiError = error instanceof ApiError ? error : null
    roleError.value =
      apiError?.code === 2002
        ? '无权限修改该用户角色（2002）：不能修改自己的角色'
        : toUserMessage(error)
    roleTraceId.value = apiError?.traceId ?? ''
    notifyError(error)
  } finally {
    roleSubmitting.value = false
  }
}

function actionsFor(row: AdminUserSummary): AdminUserStatusAction[] {
  return userStatusActions(row.status, { isSelf: isSelf(row) })
}

async function runAction(row: AdminUserSummary, action: AdminUserStatusAction): Promise<void> {
  const outcome = await confirmAction({
    ...userStatusConfirmSpec(action, { userId: row.userId, nickname: row.nickname, username: row.username }),
    reasonPlaceholder: action.requireReason ? '请填写原因（≤200 字，写入审计）' : undefined
  })
  if (!outcome.confirmed) {
    return
  }

  busyId.value = row.userId
  try {
    await updateUserStatus(row.userId, buildUserStatusRequest(action, outcome.reason))
    notifySuccess(`用户「${row.nickname || row.username}」已${action.label}`)
    await load()
  } catch (error) {
    notifyError(error)
  } finally {
    busyId.value = null
  }
}

onMounted(() => void load())
</script>

<template>
  <div class="page admin-user-list">
    <div class="page-header">
      <div>
        <h1 class="page-title">用户管理</h1>
        <p class="page-subtitle">
          共 <strong class="text-strong">{{ loading ? '—' : total }}</strong> 个账号 · 冻结/注销/角色变更将立即吊销该用户全部会话；不能修改当前登录账号自己的角色。
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-form class="filter-panel surface" :model="filters" inline @submit.prevent="applyFilters">
      <el-form-item label="关键字">
        <el-input
          v-model="filters.keyword"
          :prefix-icon="Search"
          placeholder="用户名 / 昵称 / 邮箱"
          maxlength="64"
          clearable
          @keyup.enter="applyFilters"
        />
      </el-form-item>
      <el-form-item label="角色">
        <el-select v-model="filters.role" placeholder="全部角色" clearable class="select">
          <el-option v-for="item in ROLE_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" placeholder="全部状态" clearable class="select">
          <el-option v-for="item in USER_STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">接口：<code>GET /api/v1/admin/users</code>（ADMIN，脱敏 VO）</span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="用户列表加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="empty" class="state-panel surface" description="没有符合条件的用户" />

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="users" stripe class="user-table">
          <el-table-column label="用户" min-width="180">
            <template #default="{ row }">
              <div class="user-cell">
                <span class="user-name">{{ row.nickname || row.username }}</span>
                <span class="muted user-sub">@{{ row.username }} · ID {{ row.userId }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="角色" width="110" align="center">
            <template #default="{ row }">
              <el-tag size="small" effect="plain" :type="row.role === 'ADMIN' ? 'danger' : 'info'">
                {{ roleLabel(row.role) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="statusMeta(row.status).tagType" effect="plain" size="small">
                {{ statusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="联系方式" min-width="200">
            <template #default="{ row }">
              <div class="contact-cell">
                <span>{{ row.email || '—' }}</span>
                <span class="muted">{{ row.phone || '—' }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="专业" min-width="140">
            <template #default="{ row }">
              <span class="muted">{{ row.major || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="更新时间" width="160">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.updatedAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="240" align="center" fixed="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-tag v-if="isSelf(row)" size="small" type="info" effect="plain" title="管理员不能修改自己的角色">
                  当前账号
                </el-tag>
                <el-button
                  link
                  type="primary"
                  :data-test="`role-edit-${row.userId}`"
                  :disabled="!canEditRole(row)"
                  :title="canEditRole(row) ? '修改用户角色（会吊销其全部会话）' : '不能修改当前登录账号的角色（后端 403/2002）'"
                  @click="openRoleDialog(row)"
                >
                  改角色
                </el-button>
                <el-button
                  v-for="action in actionsFor(row)"
                  :key="action.key"
                  link
                  :type="action.danger ? 'danger' : 'success'"
                  :loading="busyId === row.userId"
                  @click="runAction(row, action)"
                >
                  {{ action.label }}
                </el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="pagination-bar">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next"
          :total="total"
          :current-page="page"
          :page-size="pageSize"
          :page-sizes="[...PAGE_SIZE_OPTIONS]"
          :pager-count="7"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
        <span class="muted page-note">状态机：ACTIVE ↔ FROZEN，ACTIVE/FROZEN → CANCELLED（终态）。</span>
      </div>
    </template>

    <el-dialog
      v-model="roleDialogVisible"
      title="修改用户角色"
      width="460px"
      :close-on-click-modal="false"
      data-test="role-dialog"
    >
      <template v-if="roleTarget">
        <p class="dialog-lead">
          用户：<strong>{{ roleTarget.nickname || roleTarget.username }}</strong>
          <span class="muted">@{{ roleTarget.username }} · ID {{ roleTarget.userId }}</span>
        </p>
        <p class="dialog-lead muted">
          当前角色：{{ roleLabel(roleTarget.role) }}。变更成功后该用户全部会话立即失效，并写入审计日志。
        </p>

        <el-form label-position="top" @submit.prevent="submitRoleChange">
          <el-form-item label="目标角色">
            <el-select
              v-model="roleForm.role"
              class="full-width"
              data-test="role-select"
              placeholder="请选择目标角色"
            >
              <el-option
                v-for="item in ASSIGNABLE_ROLE_OPTIONS"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="变更原因（≤200 字，写入审计）">
            <el-input
              v-model="roleForm.reason"
              type="textarea"
              :rows="3"
              maxlength="200"
              show-word-limit
              placeholder="如：教研室任命 / 岗位调整（选填）"
            />
          </el-form-item>
          <label class="confirm-line">
            <input v-model="roleForm.confirmed" type="checkbox" data-test="role-confirm" />
            <span>我已知晓：角色变更会立即吊销该用户全部会话，并写入审计日志。</span>
          </label>
          <p v-if="roleError" class="dialog-error" data-test="role-error">{{ roleError }}</p>
          <p v-if="roleTraceId" class="trace-hint">traceId：<code>{{ roleTraceId }}</code></p>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="roleDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="roleSubmitting"
          :disabled="!roleForm.confirmed"
          data-test="role-submit"
          @click="submitRoleChange"
        >
          确认修改
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-user-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.filter-panel {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  padding: 14px 18px;
}

.filter-panel :deep(.el-form-item) {
  margin-bottom: 0;
}

.select {
  width: 150px;
}

.filter-note {
  font-size: 12px;
}

.filter-note code {
  padding: 1px 5px;
  border-radius: 5px;
  background: #f1f5f9;
}

.state-panel {
  padding: 24px;
}

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.user-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.user-cell,
.contact-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.user-name {
  color: var(--cl-ink);
  font-weight: 600;
}

.user-sub {
  font-size: 11px;
}

.contact-cell .muted {
  font-size: 12px;
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 2px 8px;
}

.pagination-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.page-note {
  font-size: 12px;
}

.dialog-lead {
  margin-bottom: 10px;
  font-size: 13px;
  line-height: 1.7;
}

.dialog-lead .muted {
  margin-left: 4px;
  font-size: 12px;
}

.full-width {
  width: 100%;
}

.confirm-line {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 2px;
  color: var(--cl-text);
  font-size: 12px;
  line-height: 1.6;
  cursor: pointer;
}

.confirm-line input {
  margin-top: 3px;
  accent-color: var(--cl-primary);
}

.dialog-error {
  margin-top: 10px;
  padding: 8px 12px;
  border: 1px solid #fecaca;
  border-radius: 8px;
  background: #fef2f2;
  color: #b91c1c;
  font-size: 12px;
}
</style>
