<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Delete, Plus, Refresh, Search } from '@element-plus/icons-vue'

import { createFaq, deleteFaq, listFaq, updateFaq } from '@/api/adminAi'
import type { FaqItem } from '@/api/adminAi'
import { ApiError, toUserMessage } from '@/api/errors'
import { confirmAction } from '@/utils/confirm'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import { positiveIntOrUndefined } from '../adminQuery'
import {
  buildFaqCreateBody,
  buildFaqUpdateBody,
  createFaqForm,
  FAQ_ANSWER_MAX,
  FAQ_QUESTION_MAX,
  faqFormFromItem,
  faqFormIssues,
  type FaqFormState
} from './adminAiHelpers'

/**
 * M3 T3.10 管理端 FAQ 运营（`/admin/ai/faq`，OPERATOR/ADMIN）。
 *
 * 对接 M2 已实现的 FAQ admin API（`Implements.md` §9.3/§9.4）：
 * - 列表：分页 + courseId 筛选（FAQ 存 ai-service PG，null=全局）；
 * - 新增/编辑：question（≤500）/answer（≤2000）/courseId/enabled 校验；
 * - 启用/禁用：`PUT` 全量覆盖 `enabled`，变更即时生效（低置信兜底读同一数据源）；
 * - 删除：二次确认后物理删除（不可恢复）。
 *
 * 错误态展示服务端 message + traceId，不白屏；权限以服务端 403 为最终裁决。
 */

const filters = reactive<{ courseId: string }>({ courseId: '' })
const page = ref(1)
const pageSize = ref(10)
const items = ref<FaqItem[]>([])
const total = ref(0)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')
const busyId = ref<number | null>(null)

const empty = computed(() => !loading.value && !errorText.value && items.value.length === 0)
const maxPage = computed(() => maxPageFor(pageSize.value))

function parseCourseFilter(): number | undefined {
  return positiveIntOrUndefined(filters.courseId)
}

async function load(): Promise<void> {
  const raw = filters.courseId.trim()
  if (raw && parseCourseFilter() === undefined) {
    notifyWarning('课程 ID 需为正整数（留空表示全部 FAQ）')
    return
  }

  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    const result = await listFaq({
      courseId: parseCourseFilter(),
      page: page.value,
      pageSize: pageSize.value
    })
    items.value = result.records ?? []
    total.value = result.total ?? 0
  } catch (error) {
    items.value = []
    total.value = 0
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
  filters.courseId = ''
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

// ---------------------------------------------------------------------------
// 新增 / 编辑弹窗
// ---------------------------------------------------------------------------

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const form = reactive<FaqFormState>(createFaqForm())
const formError = ref('')
const formTraceId = ref('')
const saving = ref(false)

const dialogTitle = computed(() => (dialogMode.value === 'create' ? '新增 FAQ' : '编辑 FAQ'))

function resetForm(): void {
  Object.assign(form, createFaqForm())
  editingId.value = null
  formError.value = ''
  formTraceId.value = ''
}

function openCreate(): void {
  resetForm()
  dialogMode.value = 'create'
  dialogVisible.value = true
}

function openEdit(item: FaqItem): void {
  Object.assign(form, faqFormFromItem(item))
  editingId.value = item.faqId
  formError.value = ''
  formTraceId.value = ''
  dialogMode.value = 'edit'
  dialogVisible.value = true
}

async function saveFaq(): Promise<void> {
  if (saving.value) {
    return
  }
  const issues = faqFormIssues(form)
  if (issues.length > 0) {
    formError.value = issues[0]
    return
  }

  saving.value = true
  formError.value = ''
  formTraceId.value = ''
  try {
    if (dialogMode.value === 'create') {
      await createFaq(buildFaqCreateBody(form))
      notifySuccess('FAQ 已创建，低置信兜底即时生效')
      page.value = 1
    } else if (editingId.value !== null) {
      await updateFaq(editingId.value, buildFaqUpdateBody(form))
      notifySuccess('FAQ 已保存，变更即时生效')
    }
    dialogVisible.value = false
    await load()
  } catch (error) {
    formError.value = toUserMessage(error)
    formTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
    notifyError(error, 'FAQ 保存失败')
  } finally {
    saving.value = false
  }
}

// ---------------------------------------------------------------------------
// 启用 / 禁用 / 删除
// ---------------------------------------------------------------------------

async function toggleEnabled(item: FaqItem, next: string | number | boolean): Promise<void> {
  if (busyId.value !== null) {
    return
  }
  const enabled = next === true
  busyId.value = item.faqId
  try {
    await updateFaq(item.faqId, {
      question: item.question,
      answer: item.answer,
      courseId: item.courseId ?? undefined,
      enabled
    })
    notifySuccess(enabled ? 'FAQ 已启用，低置信兜底将命中该条' : 'FAQ 已禁用，不再参与兜底')
    await load()
  } catch (error) {
    notifyError(error, 'FAQ 状态更新失败')
  } finally {
    busyId.value = null
  }
}

async function removeFaq(item: FaqItem): Promise<void> {
  if (busyId.value !== null) {
    return
  }
  const outcome = await confirmAction({
    title: '删除 FAQ',
    message: `确认删除 FAQ「${item.question}」？删除为物理删除、不可恢复；删除后低置信兜底不再返回该条。`,
    confirmText: '删除',
    danger: true
  })
  if (!outcome.confirmed) {
    return
  }

  busyId.value = item.faqId
  try {
    await deleteFaq(item.faqId)
    notifySuccess('FAQ 已删除')
    if (items.value.length === 1 && page.value > 1) {
      page.value -= 1
    }
    await load()
  } catch (error) {
    notifyError(error, 'FAQ 删除失败')
  } finally {
    busyId.value = null
  }
}

onMounted(() => void load())
</script>

<template>
  <div class="page admin-ai-faq" data-test="ai-faq-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">FAQ 管理</h1>
        <p class="page-subtitle">
          AI 低置信兜底使用的 FAQ 知识条目（OPERATOR/ADMIN）。变更即时生效：启用后低置信提问会优先返回该条；禁用/删除后不再参与兜底。
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" data-test="faq-create" @click="openCreate">新增 FAQ</el-button>
      </div>
    </div>

    <el-form class="filter-panel surface" :model="filters" inline @submit.prevent="applyFilters">
      <el-form-item label="课程 ID">
        <el-input
          v-model="filters.courseId"
          placeholder="如 20001；留空=全部"
          maxlength="12"
          clearable
          class="input-id"
          data-test="faq-course-filter"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit" :loading="loading" data-test="faq-search">
          查询
        </el-button>
        <el-button data-test="faq-reset" @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">
        接口：<code>GET /api/v1/admin/ai/faq?courseId=&amp;page=&amp;pageSize=</code>（courseId 留空=全部；null=全局 FAQ）
      </span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="5" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="FAQ 列表加载失败"
      :sub-title="errorText"
      data-test="faq-error"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="empty" class="state-panel surface" description="暂无 FAQ" data-test="faq-empty">
      <p class="muted empty-hint">
        可以从「AI 质量台」的低置信记录一键加入 FAQ，也可以在这里手工新增；全局 FAQ 的课程 ID 留空。
      </p>
    </el-empty>

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="items" stripe class="faq-table" data-test="faq-table">
          <el-table-column label="问题" min-width="220" show-overflow-tooltip>
            <template #default="{ row }">
              <span class="faq-question">{{ row.question }}</span>
            </template>
          </el-table-column>
          <el-table-column label="回答" min-width="260" show-overflow-tooltip>
            <template #default="{ row }">
              <span class="muted">{{ row.answer }}</span>
            </template>
          </el-table-column>
          <el-table-column label="课程" width="120" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.courseId" size="small" effect="plain">课程 {{ row.courseId }}</el-tag>
              <el-tag v-else size="small" type="info" effect="plain">全局</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }">
              <el-switch
                :model-value="row.enabled"
                :loading="busyId === row.faqId"
                :data-test="`faq-toggle-${row.faqId}`"
                active-text="启用"
                inactive-text="停用"
                inline-prompt
                @change="toggleEnabled(row, $event)"
              />
            </template>
          </el-table-column>
          <el-table-column label="更新时间" width="165">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.updatedAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center" fixed="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button link type="primary" :data-test="`faq-edit-${row.faqId}`" @click="openEdit(row)">
                  编辑
                </el-button>
                <el-button
                  link
                  type="danger"
                  :icon="Delete"
                  :loading="busyId === row.faqId"
                  :data-test="`faq-delete-${row.faqId}`"
                  @click="removeFaq(row)"
                >
                  删除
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
        <span class="muted page-note">启用/禁用走 <code>PUT /admin/ai/faq/{faqId}</code>（全量覆盖 + enabled）</span>
      </div>
    </template>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      width="660px"
      :close-on-click-modal="false"
      data-test="faq-dialog"
    >
      <el-form label-position="top" :model="form" @submit.prevent="saveFaq">
        <el-form-item :label="`问题（question，≤${FAQ_QUESTION_MAX}）`" required>
          <el-input
            v-model="form.question"
            type="textarea"
            :rows="2"
            :maxlength="FAQ_QUESTION_MAX"
            show-word-limit
            placeholder="用户可能提问的问题（与低置信 query 语义一致）"
            data-test="faq-form-question"
          />
        </el-form-item>
        <el-form-item :label="`回答（answer，≤${FAQ_ANSWER_MAX}）`" required>
          <el-input
            v-model="form.answer"
            type="textarea"
            :rows="5"
            :maxlength="FAQ_ANSWER_MAX"
            show-word-limit
            placeholder="基于课程知识库的可靠回答，避免编造"
            data-test="faq-form-answer"
          />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="课程 ID（留空 = 全局 FAQ）">
            <el-input
              v-model="form.courseId"
              placeholder="如 20001；留空表示全局"
              maxlength="12"
              clearable
              data-test="faq-form-course"
            />
          </el-form-item>
          <el-form-item label="是否启用（即时生效）">
            <el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" data-test="faq-form-enabled" />
          </el-form-item>
        </div>
        <p v-if="formError" class="inline-error" data-test="faq-form-error">{{ formError }}</p>
        <p v-if="formTraceId" class="trace-hint">traceId：<code>{{ formTraceId }}</code></p>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" data-test="faq-form-submit" @click="saveFaq">
          {{ dialogMode === 'create' ? '创建 FAQ' : '保存修改' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-ai-faq {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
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
  width: 200px;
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

.empty-hint {
  margin-top: 6px;
  font-size: 12px;
}

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.faq-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.faq-question {
  color: var(--cl-ink);
  font-weight: 600;
}

.row-actions {
  display: flex;
  justify-content: center;
  gap: 4px;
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

.page-note code {
  padding: 1px 5px;
  border-radius: 5px;
  background: #f1f5f9;
}

.form-grid {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(180px, auto);
  gap: 12px 20px;
}

.inline-error {
  margin-top: 8px;
  padding: 8px 12px;
  border: 1px solid #fecaca;
  border-radius: 8px;
  background: #fef2f2;
  color: #b91c1c;
  font-size: 12px;
}
</style>
