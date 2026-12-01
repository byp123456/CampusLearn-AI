<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'

import { fetchAuditLogs } from '@/api/admin'
import { ApiError, toUserMessage } from '@/api/errors'
import type { AuditLogItem, PageResult } from '@/api/types'
import { formatDateTime } from '@/utils/datetime'
import { notifyWarning } from '@/utils/feedback'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import { auditQueryIssues, buildAuditParams, createDefaultAuditQuery, type AuditQueryState } from '../adminQuery'

/**
 * F9 管理端审计日志（`/admin/audit`）。
 *
 * 后端 `GET /api/v1/admin/audit-logs` **尚未注册**（M1 遗留，计划本周提供）：
 * 页面按契约 Query 形状提供筛选、分页与骨架，接口不可用时展示「未就绪」说明并保留重试，
 * 接口上线后无需改前端即可直接查询（不伪造审计数据）。
 */

const state = reactive<AuditQueryState>(createDefaultAuditQuery())
const result = ref<PageResult<AuditLogItem> | null>(null)
const loading = ref(false)
const notReady = ref(false)
const errorText = ref('')
const errorTraceId = ref('')

const records = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && records.value.length === 0)
const maxPage = computed(() => maxPageFor(state.pageSize))

async function load(): Promise<void> {
  const issues = auditQueryIssues(state)
  if (issues.length > 0) {
    notifyWarning(issues[0])
    return
  }

  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    result.value = await fetchAuditLogs(buildAuditParams(state))
    notReady.value = false
  } catch (error) {
    result.value = null
    const apiError = error instanceof ApiError ? error : null
    // 后端尚未注册该路由：Spring 统一错误出口返回 404 + 3001。
    if (apiError && (apiError.httpStatus === 404 || apiError.code === 3001)) {
      notReady.value = true
    } else {
      notReady.value = false
      errorText.value = toUserMessage(error)
      errorTraceId.value = apiError?.traceId ?? ''
    }
  } finally {
    loading.value = false
  }
}

function applyFilters(): void {
  state.page = 1
  void load()
}

function resetFilters(): void {
  Object.assign(state, createDefaultAuditQuery())
  void load()
}

function handlePageChange(next: number): void {
  if (next > maxPage.value) {
    notifyWarning(`按每页 ${state.pageSize} 条计算，最多可查看第 ${maxPage.value} 页`)
    return
  }
  state.page = next
  void load()
}

function handleSizeChange(size: number): void {
  state.pageSize = size
  state.page = 1
  void load()
}

onMounted(() => void load())
</script>

<template>
  <div class="page admin-audit">
    <div class="page-header">
      <div>
        <h1 class="page-title">审计日志</h1>
        <p class="page-subtitle">
          高风险操作留痕（冻结/下架/退款等），保留 ≥180 天；仅 ADMIN 可查询（契约 §13、§10.3）。
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-alert
      v-if="notReady"
      class="not-ready"
      type="info"
      :closable="false"
      show-icon
      title="审计日志接口尚未就绪（后端计划本周提供）"
    >
      <template #default>
        <p class="not-ready-text">
          前端已按契约实现页面骨架与筛选（<code>GET /api/v1/admin/audit-logs</code>：
          actorId / action / targetType / from / to / page / pageSize）。当前请求返回 404（3001），
          页面不伪造数据；接口上线后点击「重试查询」即可直接使用。
        </p>
      </template>
    </el-alert>

    <el-form class="filter-panel surface" :model="state" inline @submit.prevent="applyFilters">
      <el-form-item label="操作人 ID">
        <el-input v-model="state.actorId" placeholder="如 10001" maxlength="12" clearable class="input-id" />
      </el-form-item>
      <el-form-item label="动作">
        <el-input v-model="state.action" placeholder="如 USER_FREEZE" maxlength="64" clearable class="input-action" />
      </el-form-item>
      <el-form-item label="目标类型">
        <el-input v-model="state.targetType" placeholder="USER / COURSE / ORDER" maxlength="32" clearable class="input-target" />
      </el-form-item>
      <el-form-item label="开始时间">
        <el-input v-model="state.from" placeholder="2026-11-30T00:00:00+08:00" class="input-time" />
      </el-form-item>
      <el-form-item label="结束时间">
        <el-input v-model="state.to" placeholder="2026-11-30T23:59:59+08:00" class="input-time" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit" :loading="loading">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">时间需为 ISO-8601（含时区偏移）；前端不做本地化转换后再提交。</span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="审计日志加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty
      v-else-if="empty"
      class="state-panel surface"
      :description="notReady ? '审计日志接口未就绪，暂无数据' : '暂无审计记录'"
    >
      <p class="muted empty-hint">
        {{ notReady
          ? '后端提供接口后，本页将展示操作人、动作、目标、结果与 traceId，可直接用于答辩演示。'
          : '管理员执行冻结/下架/退款等操作后，这里会出现对应审计记录。' }}
      </p>
      <el-button type="primary" plain :loading="loading" @click="load">重试查询</el-button>
    </el-empty>

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="records" stripe class="audit-table">
          <el-table-column label="时间" width="170">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作人" width="150">
            <template #default="{ row }">
              <div class="actor-cell">
                <span>ID {{ row.actorId }}</span>
                <span class="muted">{{ row.actorRole }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="action" label="动作" min-width="150" />
          <el-table-column label="目标" min-width="140">
            <template #default="{ row }">
              <span>{{ row.targetType }} #{{ row.targetId }}</span>
            </template>
          </el-table-column>
          <el-table-column label="结果" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.result === 'SUCCESS' ? 'success' : 'danger'" effect="plain" size="small">
                {{ row.result }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="IP" width="130">
            <template #default="{ row }">
              <span class="muted mono">{{ row.ip || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="traceId" min-width="180">
            <template #default="{ row }">
              <span class="mono muted">{{ row.traceId || '—' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="pagination-bar">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next"
          :total="total"
          :current-page="state.page"
          :page-size="state.pageSize"
          :page-sizes="[...PAGE_SIZE_OPTIONS]"
          :pager-count="7"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.admin-audit {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.not-ready-text {
  margin-top: 4px;
  color: var(--cl-text);
  font-size: 12px;
  line-height: 1.7;
}

.not-ready-text code {
  padding: 1px 5px;
  border-radius: 5px;
  background: #f1f5f9;
  font-family: 'JetBrains Mono', Consolas, monospace;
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

.input-id {
  width: 110px;
}

.input-action {
  width: 170px;
}

.input-target {
  width: 150px;
}

.input-time {
  width: 230px;
}

.filter-note {
  font-size: 12px;
}

.state-panel {
  padding: 24px;
}

.empty-hint {
  margin: 6px 0 14px;
  font-size: 12px;
}

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.audit-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.actor-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 13px;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
}

.pagination-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
</style>
