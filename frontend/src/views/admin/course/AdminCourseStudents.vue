<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Refresh, Search } from '@element-plus/icons-vue'

import { ApiError } from '@/api/errors'
import { fetchCourseStudentProgress } from '@/api/learning'
import type { LearningStatus, LearningStatusFilter, PageResult, StudentProgress } from '@/api/types'
import {
  LEARNING_STATUS_FILTER_OPTIONS,
  learningStatusMeta
} from '@/config/learningOptions'
import { formatDateTime } from '@/utils/datetime'
import { notifyWarning } from '@/utils/feedback'
import { describeLearningError } from '@/utils/learningErrors'
import { clampProgressPercent } from '@/views/learning/learningProgress'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import CourseLearningOverviewDialog from '@/views/learning/components/CourseLearningOverviewDialog.vue'

/**
 * 管理端学生学习进度（M1.8，`/admin/courses/:courseId/students`）。
 *
 * - 只读分页：`GET /courses/{courseId}/learning/students?status&page&pageSize`；
 *   权限 TEACHER 本人课程 / OPERATOR / ADMIN（服务端 403/2002 兜底）；
 * - 状态筛选 ALL/NOT_STARTED/IN_PROGRESS/COMPLETED（`ALL` 不传 query）；
 * - 列：学生（昵称/userId）、状态、进度条、完成章节/总章节、最近学习时间；
 * - 入口：课程管理列表「学习进度」、课程编辑页「销售与学习」卡片。
 */

const route = useRoute()
const router = useRouter()

const filters = reactive<{ status: LearningStatusFilter }>({ status: 'ALL' })
const page = ref(1)
const pageSize = ref(10)
const result = ref<PageResult<StudentProgress> | null>(null)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')
const overviewVisible = ref(false)

const courseId = computed(() => {
  const raw = Array.isArray(route.params.courseId) ? route.params.courseId[0] : route.params.courseId
  return Number(raw)
})
const courseTitle = computed(() => {
  const raw = route.query.title
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' ? value : ''
})
const students = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const maxPage = computed(() => maxPageFor(pageSize.value))
const empty = computed(() => !loading.value && !errorText.value && students.value.length === 0)

function statusTagType(status: LearningStatus): 'success' | 'info' | 'warning' | 'danger' {
  return learningStatusMeta(status).tagType
}

function statusLabel(status: LearningStatus): string {
  return learningStatusMeta(status).label
}

async function load(): Promise<void> {
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    errorText.value = '课程 ID 无效，无法查看学生学习进度'
    result.value = null
    return
  }

  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    result.value = await fetchCourseStudentProgress(id, {
      status: filters.status,
      page: page.value,
      pageSize: pageSize.value
    })
  } catch (error) {
    result.value = null
    const apiError = error instanceof ApiError ? error : null
    if (apiError?.code === 2002) {
      errorText.value = '无权查看该课程的学习数据（2002）：教师只能查看本人课程。'
    } else if (apiError?.code === 3001) {
      errorText.value = '课程不存在（3001），可能已被删除。'
    } else {
      errorText.value = describeLearningError(error).message
    }
    errorTraceId.value = apiError?.traceId ?? ''
  } finally {
    loading.value = false
  }
}

function applyFilters(): void {
  page.value = 1
  void load()
}

function resetFilters(): void {
  filters.status = 'ALL'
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

function goCourseList(): void {
  void router.push({ name: 'admin-courses' })
}

function goCourseEdit(): void {
  if (courseId.value > 0) {
    void router.push({ name: 'admin-course-edit', params: { id: courseId.value } })
  }
}

watch(
  courseId,
  () => {
    page.value = 1
    void load()
  },
  { immediate: true }
)
</script>

<template>
  <div class="page admin-course-students" data-test="students-page">
    <el-breadcrumb separator="/" class="crumbs">
      <el-breadcrumb-item :to="{ name: 'admin-courses' }">课程管理</el-breadcrumb-item>
      <el-breadcrumb-item>学生学习进度</el-breadcrumb-item>
    </el-breadcrumb>

    <div class="page-header">
      <div>
        <h1 class="page-title">学生学习进度</h1>
        <p class="page-subtitle">
          课程 ID {{ courseId }}<template v-if="courseTitle"> · {{ courseTitle }}</template>
          · 共
          <strong class="text-strong" data-test="students-total">{{ loading ? '—' : total }}</strong>
          名学习者（只读聚合，不展示学习记录明细）
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="ArrowLeft" @click="goCourseEdit">返回课程编辑</el-button>
        <el-button data-test="students-overview" @click="overviewVisible = true">学习概览</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-form class="filter-panel surface" :model="filters" inline @submit.prevent="applyFilters">
      <el-form-item label="学习状态">
        <el-select
          v-model="filters.status"
          placeholder="全部状态"
          class="status-select"
          data-test="students-status-filter"
          @change="applyFilters"
        >
          <el-option
            v-for="option in LEARNING_STATUS_FILTER_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">
        接口：<code>GET /api/v1/courses/{courseId}/learning/students</code>
        （教师本人课程 / OPERATOR / ADMIN）
      </span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="warning"
      title="学生学习进度加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <div class="error-actions">
          <el-button @click="goCourseList">返回课程管理</el-button>
          <el-button type="primary" @click="load">重新加载</el-button>
        </div>
      </template>
    </el-result>

    <el-empty
      v-else-if="empty"
      class="state-panel surface"
      description="当前筛选条件下暂无学习者"
      data-test="students-empty"
    >
      <p class="muted empty-hint">
        学习者在上架课程页面「开始学习」（免费课）或支付成功后自动开通，开通后学习进度由服务端按章节合并。
      </p>
      <el-button type="primary" @click="goCourseEdit">返回课程编辑</el-button>
    </el-empty>

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="students" stripe class="students-table" data-test="students-table">
          <el-table-column label="学生" min-width="200">
            <template #default="{ row }">
              <div class="student-cell">
                <span class="student-name">{{ row.nickname }}</span>
                <span class="muted student-id">userId {{ row.userId }}</span>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" effect="plain" size="small">
                {{ statusLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>

          <el-table-column label="学习进度" min-width="200">
            <template #default="{ row }">
              <div class="progress-cell">
                <el-progress
                  :percentage="clampProgressPercent(row.progressPercent)"
                  :stroke-width="8"
                  :show-text="false"
                  class="progress-bar"
                />
                <span class="progress-value">{{ clampProgressPercent(row.progressPercent) }}%</span>
              </div>
            </template>
          </el-table-column>

          <el-table-column label="完成章节" width="120" align="right">
            <template #default="{ row }">
              <span class="chapter-progress">{{ row.completedChapters }}/{{ row.totalChapters }}</span>
            </template>
          </el-table-column>

          <el-table-column label="最近学习时间" width="180">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.lastStudiedAt) }}</span>
            </template>
          </el-table-column>

          <el-table-column label="开通时间" width="180">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.enrolledAt) }}</span>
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
        <span class="muted page-note">
          学习进度只前进不后退；完成状态由服务端推导，不可回退。
        </span>
      </div>
    </template>

    <CourseLearningOverviewDialog
      v-model="overviewVisible"
      :course-id="courseId > 0 ? courseId : null"
      :course-title="courseTitle"
    />
  </div>
</template>

<style scoped>
.admin-course-students {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.crumbs {
  padding: 0 2px;
}

.header-actions {
  display: flex;
  flex-wrap: wrap;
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

.status-select {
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
  padding: 24px;
}

.empty-hint {
  max-width: 520px;
  margin-bottom: 12px;
  font-size: 12px;
  line-height: 1.7;
}

.error-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
  margin-top: 8px;
}

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.students-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.student-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.student-name {
  color: var(--cl-ink);
  font-weight: 600;
}

.student-id {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
}

.progress-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.progress-bar {
  flex: 1;
}

.progress-value {
  min-width: 40px;
  color: var(--cl-primary);
  font-variant-numeric: tabular-nums;
  font-weight: 700;
  text-align: right;
}

.chapter-progress {
  color: var(--cl-ink);
  font-variant-numeric: tabular-nums;
  font-weight: 600;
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

@media (max-width: 760px) {
  .header-actions {
    width: 100%;
  }
}
</style>
