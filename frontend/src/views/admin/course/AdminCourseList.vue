<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'

import { changeCourseStatus, fetchManagedCourses, forceOffShelfCourse } from '@/api/course'
import { ApiError, toUserMessage } from '@/api/errors'
import type { CourseStatus, CourseSummary, PageResult } from '@/api/types'
import { COURSE_STATUS_META, DIFFICULTY_LABELS } from '@/config/courseOptions'
import { useAuthStore } from '@/stores/auth'
import { confirmAction } from '@/utils/confirm'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import { formatPrice } from '@/utils/money'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import CourseLearningOverviewDialog from '@/views/learning/components/CourseLearningOverviewDialog.vue'
import {
  buildCourseStatusRequest,
  courseStatusActions,
  courseStatusConfirmSpec,
  type CourseStatusAction
} from './courseFormRules'

/**
 * F8 管理端课程列表（`/admin/courses`）。
 *
 * - 通过 `GET /courses/manage` 查看全部状态课程（含 DRAFT/OFF_SHELF；教师仅本人课程）；
 * - 上架/下架：二次确认 + 原因；ADMIN 的下架走 `PATCH /admin/courses/{id}/status`（强制下架，写审计）。
 */

const router = useRouter()
const auth = useAuthStore()

const filters = reactive<{ keyword: string; status: CourseStatus | '' }>({ keyword: '', status: '' })
const result = ref<PageResult<CourseSummary> | null>(null)
const page = ref(1)
const pageSize = ref(10)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')
const busyId = ref<number | null>(null)

/** 学习概览（P1）弹窗：教师本人课程/OPERATOR/ADMIN 可见。 */
const overviewVisible = ref(false)
const overviewCourseId = ref<number | null>(null)
const overviewCourseTitle = ref('')

const courses = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && courses.value.length === 0)
const maxPage = computed(() => maxPageFor(pageSize.value))

const STATUS_FILTER_OPTIONS: ReadonlyArray<{ value: CourseStatus; label: string }> = [
  { value: 'DRAFT', label: COURSE_STATUS_META.DRAFT.label },
  { value: 'ON_SHELF', label: COURSE_STATUS_META.ON_SHELF.label },
  { value: 'OFF_SHELF', label: COURSE_STATUS_META.OFF_SHELF.label }
]

function statusTagType(status: string): 'success' | 'info' | 'warning' | 'danger' {
  return COURSE_STATUS_META[status as CourseStatus]?.tagType ?? 'info'
}

function statusLabel(status: string): string {
  return COURSE_STATUS_META[status as CourseStatus]?.label ?? status
}

function difficultyLabel(difficulty: string): string {
  return DIFFICULTY_LABELS[difficulty as keyof typeof DIFFICULTY_LABELS] ?? difficulty
}

async function load(): Promise<void> {
  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    result.value = await fetchManagedCourses({
      keyword: filters.keyword.trim() || undefined,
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

function statusActions(course: CourseSummary): CourseStatusAction[] {
  return courseStatusActions(course.status, auth.role)
}

async function runStatusAction(course: CourseSummary, action: CourseStatusAction): Promise<void> {
  const outcome = await confirmAction({
    ...courseStatusConfirmSpec(action, { courseId: course.courseId, title: course.title }),
    reasonPlaceholder: action.requireReason ? '请填写原因（≤200 字，写入审计）' : undefined
  })
  if (!outcome.confirmed) {
    return
  }

  busyId.value = course.courseId
  try {
    const payload = buildCourseStatusRequest(action, outcome.reason)
    if (action.endpoint === 'admin') {
      await forceOffShelfCourse(course.courseId, payload)
    } else {
      await changeCourseStatus(course.courseId, payload)
    }
    notifySuccess(action.target === 'ON_SHELF' ? '课程已上架' : '课程已下架')
    await load()
  } catch (error) {
    notifyError(error)
  } finally {
    busyId.value = null
  }
}

function goEdit(course: CourseSummary): void {
  void router.push({ name: 'admin-course-edit', params: { id: course.courseId } })
}

/** M1.8：课程学习人数列 → 学生学习进度页（教师本人/运营/管理员）。 */
function goStudents(course: CourseSummary): void {
  void router.push({
    name: 'admin-course-students',
    params: { courseId: course.courseId },
    query: { title: course.title }
  })
}

function openOverview(course: CourseSummary): void {
  overviewCourseId.value = course.courseId
  overviewCourseTitle.value = course.title
  overviewVisible.value = true
}

function goCreate(): void {
  void router.push({ name: 'admin-course-new' })
}

onMounted(() => void load())
</script>

<template>
  <div class="page admin-course-list">
    <div class="page-header">
      <div>
        <h1 class="page-title">课程管理</h1>
        <p class="page-subtitle">
          共 <strong class="text-strong">{{ loading ? '—' : total }}</strong> 门课程（含草稿与已下架）
          · 当前角色：{{ auth.role }}
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="goCreate">新建课程</el-button>
      </div>
    </div>

    <el-form class="filter-panel surface" :model="filters" inline @submit.prevent="applyFilters">
      <el-form-item label="课程标题">
        <el-input
          v-model="filters.keyword"
          :prefix-icon="Search"
          placeholder="按标题模糊搜索"
          maxlength="64"
          clearable
          @keyup.enter="applyFilters"
        />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" placeholder="全部状态" clearable class="status-select">
          <el-option v-for="item in STATUS_FILTER_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">
        接口：<code>GET /api/v1/courses/manage</code>（教师仅本人课程；OPERATOR/ADMIN 全量）
      </span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="课程列表加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="empty" class="state-panel surface" description="没有符合条件的课程">
      <el-button type="primary" :icon="Plus" @click="goCreate">新建课程</el-button>
    </el-empty>

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="courses" stripe class="course-table">
          <el-table-column label="课程" min-width="240">
            <template #default="{ row }">
              <div class="course-cell">
                <span class="course-title">{{ row.title }}</span>
                <span class="muted course-id">ID {{ row.courseId }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="category" label="分类" width="120" />
          <el-table-column label="难度" width="100">
            <template #default="{ row }">
              {{ difficultyLabel(row.difficulty) }}
            </template>
          </el-table-column>
          <el-table-column label="价格" width="120" align="right">
            <template #default="{ row }">
              <span class="price">{{ formatPrice(row.priceCent) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="studentCount" label="学习人数" width="100" align="right" />
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" effect="plain" size="small">
                {{ statusLabel(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="360" align="center">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button link type="primary" @click="goStudents(row)">学习进度</el-button>
                <el-button link type="primary" @click="openOverview(row)">学习概览</el-button>
                <el-button link type="primary" @click="goEdit(row)">编辑</el-button>
                <el-button
                  v-for="action in statusActions(row)"
                  :key="action.key"
                  link
                  :type="action.danger ? 'danger' : 'success'"
                  :loading="busyId === row.courseId"
                  @click="runStatusAction(row, action)"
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
        <span class="muted page-note">上下架与强制下架均二次确认，原因写入审计日志。</span>
      </div>
    </template>

    <CourseLearningOverviewDialog
      v-model="overviewVisible"
      :course-id="overviewCourseId"
      :course-title="overviewCourseTitle"
    />
  </div>
</template>

<style scoped>
.admin-course-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.header-actions {
  display: flex;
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

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.course-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.course-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.course-title {
  color: var(--cl-ink);
  font-weight: 600;
}

.course-id {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 11px;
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
</style>
