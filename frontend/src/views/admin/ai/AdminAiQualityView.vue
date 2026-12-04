<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'

import { createFaq, getQualityMetrics, listLowConfidence } from '@/api/adminAi'
import type { LowConfidenceRecord, QualityMetrics } from '@/api/adminAi'
import { ApiError, toUserMessage } from '@/api/errors'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import {
  buildFaqCreateBody,
  buildLowConfidenceParams,
  buildMetricsParams,
  createDefaultQualityQuery,
  createFaqForm,
  defaultMetricsRange,
  fallbackTypeLabel,
  fallbackTypeTagType,
  FALLBACK_TYPE_OPTIONS,
  faqFormIssues,
  formatSimilarity,
  METRICS_DEFAULT_DAYS,
  metricCardsFor,
  metricsRangeIssues,
  qualityQueryIssues,
  QUALITY_METRICS_CALIBER_TEXT,
  type FaqFormState,
  type MetricsRangeState,
  type QualityQueryState
} from './adminAiHelpers'

/**
 * M3 T3.10 管理端 AI 质量台（`/admin/ai/quality`，OPERATOR/ADMIN）。
 *
 * - 指标卡：§9.2 六个字段，统一「口径说明」提示（Spec §8：近似/自启动累计/0 值原因），
 *   每个指标卡用 el-tooltip 展示单指标口径，**不伪造准确 BI**；
 * - 低置信列表：§9.1 分页 + courseId/from/to/fallbackType 筛选；
 * - 行操作「加入 FAQ」：弹窗预填 `question=queryPreview`、`courseId` 可预填，`answer` 人工撰写，
 *   调用 §9.3 `POST /admin/ai/faq` 后刷新列表（D-M3-06「加入 FAQ」为业务组合动作）。
 *
 * 全部请求为 mock 可测（Vitest），页面错误态不白屏；权限以服务端 403 为最终裁决。
 */

const state = reactive<QualityQueryState>(createDefaultQualityQuery())
const records = ref<LowConfidenceRecord[]>([])
const total = ref(0)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')

const metrics = ref<QualityMetrics | null>(null)
const metricsLoading = ref(false)
const metricsErrorText = ref('')
const metricsTraceId = ref('')
const metricsRange = reactive<MetricsRangeState>(defaultMetricsRange())

const cards = computed(() => metricCardsFor(metrics.value))
const empty = computed(() => !loading.value && !errorText.value && records.value.length === 0)
const maxPage = computed(() => maxPageFor(state.pageSize))
const caliberText = QUALITY_METRICS_CALIBER_TEXT

async function loadRecords(): Promise<void> {
  const issues = qualityQueryIssues(state)
  if (issues.length > 0) {
    notifyWarning(issues[0])
    return
  }

  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    const page = await listLowConfidence(buildLowConfidenceParams(state))
    records.value = page.records ?? []
    total.value = page.total ?? 0
  } catch (error) {
    records.value = []
    total.value = 0
    errorText.value = toUserMessage(error)
    errorTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    loading.value = false
  }
}

async function loadMetrics(): Promise<void> {
  const issues = metricsRangeIssues(metricsRange)
  if (issues.length > 0) {
    notifyWarning(issues[0])
    return
  }

  metricsLoading.value = true
  metricsErrorText.value = ''
  metricsTraceId.value = ''
  try {
    metrics.value = await getQualityMetrics(buildMetricsParams(metricsRange))
  } catch (error) {
    metrics.value = null
    metricsErrorText.value = toUserMessage(error)
    metricsTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    metricsLoading.value = false
  }
}

function applyFilters(): void {
  state.page = 1
  void loadRecords()
}

function resetFilters(): void {
  Object.assign(state, createDefaultQualityQuery())
  void loadRecords()
}

function handlePageChange(next: number): void {
  if (next > maxPage.value) {
    notifyWarning(`按每页 ${state.pageSize} 条计算，最多可查看第 ${maxPage.value} 页`)
    return
  }
  state.page = next
  void loadRecords()
}

function handleSizeChange(size: number): void {
  state.pageSize = size
  state.page = 1
  void loadRecords()
}

// ---------------------------------------------------------------------------
// 「加入 FAQ」弹窗（§9.3）
// ---------------------------------------------------------------------------

const faqDialogVisible = ref(false)
const faqSource = ref<LowConfidenceRecord | null>(null)
const faqForm = reactive<FaqFormState>(createFaqForm())
const faqFormError = ref('')
const faqTraceId = ref('')
const faqSubmitting = ref(false)

function openFaqDialog(record: LowConfidenceRecord): void {
  faqSource.value = record
  Object.assign(faqForm, createFaqForm(), {
    // 预填：question = queryPreview（人工可再改），courseId 可预填，answer 由人工撰写。
    question: record.queryPreview,
    courseId: record.courseId ? String(record.courseId) : '',
    enabled: true
  })
  faqFormError.value = ''
  faqTraceId.value = ''
  faqDialogVisible.value = true
}

async function submitFaq(): Promise<void> {
  if (faqSubmitting.value) {
    return
  }
  const issues = faqFormIssues(faqForm)
  if (issues.length > 0) {
    faqFormError.value = issues[0]
    return
  }

  faqSubmitting.value = true
  faqFormError.value = ''
  faqTraceId.value = ''
  try {
    const created = await createFaq(buildFaqCreateBody(faqForm))
    notifySuccess(`已加入 FAQ（faqId=${created.faqId}），低置信兜底将优先命中该条记录`)
    faqDialogVisible.value = false
    await loadRecords()
  } catch (error) {
    faqFormError.value = toUserMessage(error)
    faqTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
    notifyError(error, '加入 FAQ 失败')
  } finally {
    faqSubmitting.value = false
  }
}

function refreshAll(): void {
  void loadMetrics()
  void loadRecords()
}

onMounted(() => {
  refreshAll()
})
</script>

<template>
  <div class="page admin-ai-quality" data-test="ai-quality-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">AI 质量台</h1>
        <p class="page-subtitle">
          低置信 query 与兜底/熔断指标（OPERATOR/ADMIN）。可一键把低置信问题「加入 FAQ」，人工补全回答后即时生效（ADMIN-02/ADMIN-03）。
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading || metricsLoading" @click="refreshAll">
        刷新
      </el-button>
    </div>

    <section class="surface metrics-panel" data-test="metrics-panel">
      <header class="panel-header">
        <div>
          <h2 class="panel-title">AI 答疑指标（近 {{ METRICS_DEFAULT_DAYS }} 天 · 近似口径）</h2>
          <p class="panel-subtitle muted">
            统计区间 {{ metricsRange.from }} ~ {{ metricsRange.to }}；指标自进程启动累计/采样，非精确 BI。
            granularity（hour/day）为 P0 契约兼容字段：返回单一汇总，暂不按时间分桶。
          </p>
        </div>
        <div class="metrics-actions">
          <el-select
            v-model="metricsRange.granularity"
            class="granularity-select"
            data-test="metrics-granularity"
            @change="loadMetrics"
          >
            <el-option label="按天（day）" value="day" />
            <el-option label="按小时（hour）" value="hour" />
          </el-select>
          <el-button size="small" :loading="metricsLoading" data-test="metrics-refresh" @click="loadMetrics">
            刷新指标
          </el-button>
        </div>
      </header>

      <el-alert
        class="caliber-alert"
        type="info"
        :closable="false"
        show-icon
        title="指标口径说明（M3 P0 近似口径，不伪造准确 BI）"
        data-test="caliber-alert"
      >
        <template #default>
          <p class="caliber-text">{{ caliberText }}</p>
        </template>
      </el-alert>

      <div v-if="metricsLoading" class="state-block">
        <el-skeleton animated :rows="2" />
      </div>

      <el-alert
        v-else-if="metricsErrorText"
        class="metrics-error"
        type="warning"
        :closable="false"
        show-icon
        :title="`指标加载失败：${metricsErrorText}`"
        data-test="metrics-error"
      >
        <template #default>
          <p v-if="metricsTraceId" class="trace-hint">traceId：<code>{{ metricsTraceId }}</code></p>
          <el-button size="small" :loading="metricsLoading" @click="loadMetrics">重试加载指标</el-button>
        </template>
      </el-alert>

      <div v-else class="metric-grid">
        <el-tooltip
          v-for="card in cards"
          :key="card.key"
          :content="card.hint"
          placement="top"
          effect="light"
          :show-after="120"
        >
          <div class="metric-card" :data-test="`metric-${card.key}`">
            <span class="metric-label">{{ card.label }}</span>
            <strong class="metric-value">
              {{ card.value }}<small v-if="card.unit" class="metric-unit">{{ card.unit }}</small>
            </strong>
            <span class="metric-hint">口径见 tooltip</span>
          </div>
        </el-tooltip>
      </div>
    </section>

    <section class="surface low-confidence-panel">
      <header class="panel-header">
        <div>
          <h2 class="panel-title">低置信 query 列表</h2>
          <p class="panel-subtitle muted">
            `queryPreview` 为脱敏截断值；topSimilarity 越低越需要人工关注。traceId 可串联 ai-service 日志。
          </p>
        </div>
        <span class="muted total-note">共 <strong class="text-strong">{{ loading ? '—' : total }}</strong> 条</span>
      </header>

      <el-form class="filter-panel" :model="state" inline @submit.prevent="applyFilters">
        <el-form-item label="课程 ID">
          <el-input
            v-model="state.courseId"
            placeholder="如 20001"
            maxlength="12"
            clearable
            class="input-id"
            data-test="quality-course-id"
          />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-input
            v-model="state.from"
            placeholder="2026-12-01T00:00:00+08:00"
            clearable
            class="input-time"
            data-test="quality-from"
          />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-input
            v-model="state.to"
            placeholder="2026-12-04T23:59:59+08:00"
            clearable
            class="input-time"
            data-test="quality-to"
          />
        </el-form-item>
        <el-form-item label="兜底类型">
          <el-select
            v-model="state.fallbackType"
            placeholder="全部类型"
            clearable
            class="input-fallback"
            data-test="quality-fallback"
          >
            <el-option
              v-for="item in FALLBACK_TYPE_OPTIONS"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" native-type="submit" :loading="loading" data-test="quality-search">
            查询
          </el-button>
          <el-button data-test="quality-reset" @click="resetFilters">重置</el-button>
        </el-form-item>
        <span class="muted filter-note">
          时间需为 ISO-8601（含时区偏移）；接口：<code>GET /api/v1/admin/ai/quality/low-confidence</code>
        </span>
      </el-form>

      <div v-if="loading" class="state-panel">
        <el-skeleton animated :rows="5" />
      </div>

      <el-result
        v-else-if="errorText"
        class="state-panel"
        icon="error"
        title="低置信列表加载失败"
        :sub-title="errorText"
        data-test="quality-error"
      >
        <template #extra>
          <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
          <el-button type="primary" @click="loadRecords">重新加载</el-button>
        </template>
      </el-result>

      <el-empty v-else-if="empty" class="state-panel" description="暂无低置信记录" data-test="quality-empty">
        <p class="muted empty-hint">
          出现「检索相似度低于阈值」的提问时，ai-service 会落库低置信记录，可在这里加入 FAQ 形成运营闭环。
        </p>
      </el-empty>

      <template v-else>
        <div class="table-wrap">
          <el-table :data="records" stripe class="low-confidence-table" data-test="low-confidence-table">
            <el-table-column label="问题预览" min-width="240" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="query-preview">{{ row.queryPreview }}</span>
              </template>
            </el-table-column>
            <el-table-column label="traceId" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="mono muted">{{ row.traceId }}</span>
              </template>
            </el-table-column>
            <el-table-column label="课程 ID" width="110" align="center">
              <template #default="{ row }">
                <span>{{ row.courseId ?? '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="兜底类型" width="130" align="center">
              <template #default="{ row }">
                <el-tag :type="fallbackTypeTagType(row.fallbackType)" effect="plain" size="small">
                  {{ fallbackTypeLabel(row.fallbackType) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="topSimilarity" width="130" align="center">
              <template #default="{ row }">
                <span class="mono">{{ formatSimilarity(row.topSimilarity) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="创建时间" width="165">
              <template #default="{ row }">
                <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130" align="center" fixed="right">
              <template #default="{ row }">
                <el-button
                  link
                  type="primary"
                  :data-test="`faq-from-${row.id}`"
                  @click="openFaqDialog(row)"
                >
                  加入 FAQ
                </el-button>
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
          <span class="muted page-note">
            `fallbackType` 枚举：NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY（契约 §6.1）
          </span>
        </div>
      </template>
    </section>

    <el-dialog
      v-model="faqDialogVisible"
      title="从低置信 query 加入 FAQ"
      width="640px"
      :close-on-click-modal="false"
      data-test="faq-from-dialog"
    >
      <template v-if="faqSource">
        <p class="dialog-lead">
          来源记录：<span class="mono">traceId {{ faqSource.traceId }}</span> ·
          课程 {{ faqSource.courseId ?? '—' }} · 相似度
          <span class="mono">{{ formatSimilarity(faqSource.topSimilarity) }}</span> ·
          {{ fallbackTypeLabel(faqSource.fallbackType) }}
        </p>
        <p class="dialog-lead muted">
          问题已预填（可人工修正），回答必须人工撰写；创建后 FAQ 即时生效，低置信兜底会读取同一数据源。
        </p>

        <el-form label-position="top" @submit.prevent="submitFaq">
          <el-form-item label="问题（question，≤500）" required>
            <el-input
              v-model="faqForm.question"
              type="textarea"
              :rows="2"
              maxlength="500"
              show-word-limit
              data-test="faq-question"
            />
          </el-form-item>
          <el-form-item label="回答（answer，≤2000，人工撰写）" required>
            <el-input
              v-model="faqForm.answer"
              type="textarea"
              :rows="5"
              maxlength="2000"
              show-word-limit
              placeholder="请基于课程知识库撰写可靠回答（避免编造）"
              data-test="faq-answer"
            />
          </el-form-item>
          <el-form-item label="课程 ID（留空 = 全局 FAQ）">
            <el-input
              v-model="faqForm.courseId"
              placeholder="如 20001；留空表示全局 FAQ"
              maxlength="12"
              clearable
              data-test="faq-course"
            />
          </el-form-item>
          <p v-if="faqFormError" class="inline-error" data-test="faq-form-error">{{ faqFormError }}</p>
          <p v-if="faqTraceId" class="trace-hint">traceId：<code>{{ faqTraceId }}</code></p>
        </el-form>
      </template>

      <template #footer>
        <el-button @click="faqDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="faqSubmitting"
          data-test="faq-submit"
          @click="submitFaq"
        >
          保存并启用
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-ai-quality {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.metrics-panel,
.low-confidence-panel {
  padding: 20px 22px;
}

.panel-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.panel-title {
  color: var(--cl-ink);
  font-size: 16px;
  font-weight: 700;
}

.panel-subtitle {
  margin-top: 4px;
  max-width: 760px;
  font-size: 12px;
  line-height: 1.7;
  word-break: break-all;
}

.metrics-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.granularity-select {
  width: 140px;
}

.caliber-alert {
  margin-bottom: 14px;
}

.caliber-text {
  font-size: 12px;
  line-height: 1.75;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 12px;
}

.metric-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 16px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: #f8fafc;
  cursor: help;
}

.metric-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.metric-value {
  color: var(--cl-ink);
  font-size: 22px;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}

.metric-unit {
  margin-left: 4px;
  color: var(--cl-muted);
  font-size: 12px;
  font-weight: 500;
}

.metric-hint {
  color: var(--cl-muted);
  font-size: 11px;
  opacity: 0.8;
}

.state-block {
  padding: 6px 0;
}

.metrics-error {
  margin-top: 4px;
}

.total-note {
  font-size: 12px;
}

.text-strong {
  color: var(--cl-ink);
}

.filter-panel {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  margin-bottom: 12px;
}

.filter-panel :deep(.el-form-item) {
  margin-bottom: 0;
}

.input-id {
  width: 120px;
}

.input-time {
  width: 240px;
}

.input-fallback {
  width: 160px;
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
  padding: 12px 0;
}

.empty-hint {
  margin-top: 6px;
  font-size: 12px;
}

.table-wrap {
  overflow: hidden;
}

.low-confidence-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.query-preview {
  color: var(--cl-ink);
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
}

.pagination-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 12px;
}

.page-note {
  font-size: 12px;
}

.dialog-lead {
  margin-bottom: 8px;
  font-size: 13px;
  line-height: 1.7;
  word-break: break-all;
}

.dialog-lead.muted {
  font-size: 12px;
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
