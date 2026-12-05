<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Reading, Refresh, Search } from '@element-plus/icons-vue'

import { ApiError } from '@/api/errors'
import { fetchContinueLearning, fetchLearningCourses } from '@/api/learning'
import type { ContinueLearningItem, LearningCourseSummary, PageResult } from '@/api/types'
import {
  LEARNING_STATUS_FILTER_OPTIONS,
  learningStatusFilterLabel,
  learningStatusMeta
} from '@/config/learningOptions'
import { formatDateTime } from '@/utils/datetime'
import { notifyWarning } from '@/utils/feedback'
import { describeLearningError } from '@/utils/learningErrors'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import { clampProgressPercent } from './learningProgress'
import {
  buildLearningCoursesApiParams,
  buildLearningQuery,
  createDefaultLearningQuery,
  parseLearningQuery,
  type LearningListQueryState
} from './learningQuery'

/**
 * M1.7 我的学习（`/learning`）：已开通课程列表 + 状态筛选 + 分页 + 继续学习入口。
 *
 * - 列表：`GET /learning/courses`（仅本人；排序以服务端为准）；
 * - 继续学习：`GET /learning/continue`（P1）——无记录返回 `data:null`，空态隐藏入口；
 *   接口未就绪/失败时静默降级，不阻塞主列表（P1 不阻塞出口）。
 */

const route = useRoute()
const router = useRouter()

const state = reactive<LearningListQueryState>(createDefaultLearningQuery())
const result = ref<PageResult<LearningCourseSummary> | null>(null)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')

const continueLearning = ref<ContinueLearningItem | null>(null)
const continueLoading = ref(false)

let requestSeq = 0

const courses = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && courses.value.length === 0)
const maxPage = computed(() => maxPageFor(state.pageSize))
const activeStatusLabel = computed(() => learningStatusFilterLabel(state.status))
const hasContinue = computed(() => continueLearning.value !== null)

function progressOf(course: LearningCourseSummary): number {
  return clampProgressPercent(course.progressPercent)
}

function statusOf(course: LearningCourseSummary) {
  return learningStatusMeta(course.status)
}

function coverInitial(course: LearningCourseSummary): string {
  return course.title.trim().slice(0, 1).toUpperCase() || 'C'
}

function courseActionLabel(course: LearningCourseSummary): string {
  if (course.status === 'COMPLETED') {
    return '回看课程'
  }
  return course.status === 'IN_PROGRESS' ? '继续学习' : '开始学习'
}

async function loadContinue(): Promise<void> {
  continueLoading.value = true
  try {
    continueLearning.value = await fetchContinueLearning()
  } catch {
    // P1 接口：未实现/网络异常时退化为「暂无继续学习」，不打扰用户也不阻塞列表。
    continueLearning.value = null
  } finally {
    continueLoading.value = false
  }
}

async function load(): Promise<void> {
  const seq = ++requestSeq
  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    const page = await fetchLearningCourses(buildLearningCoursesApiParams(state))
    if (seq !== requestSeq) {
      return
    }
    result.value = page
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }
    result.value = null
    errorText.value = describeLearningError(error).message
    errorTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

function navigate(next: LearningListQueryState): void {
  const target = buildLearningQuery(next)
  const current = buildLearningQuery(parseLearningQuery(route.query))
  if (JSON.stringify(target) === JSON.stringify(current)) {
    void load()
    return
  }
  router.push({ name: 'learning', query: target }).catch(() => undefined)
}

function applyFilters(): void {
  state.page = 1
  navigate(state)
}

function resetFilters(): void {
  Object.assign(state, createDefaultLearningQuery())
  navigate(state)
}

function handlePageChange(page: number): void {
  if (page === state.page) {
    return
  }
  if (page > maxPage.value) {
    notifyWarning(`按每页 ${state.pageSize} 门计算，最多可查看第 ${maxPage.value} 页`)
    return
  }
  state.page = page
  navigate(state)
}

function handleSizeChange(size: number): void {
  if (size === state.pageSize) {
    return
  }
  state.pageSize = size
  state.page = 1
  navigate(state)
}

function openCourse(course: LearningCourseSummary): void {
  void router.push({ name: 'learning-detail', params: { courseId: course.courseId } })
}

function openCourseById(courseId: number): void {
  void router.push({ name: 'learning-detail', params: { courseId } })
}

function goCourseSquare(): void {
  void router.push({ name: 'courses' })
}

watch(
  () => route.query,
  (query) => {
    Object.assign(state, parseLearningQuery(query))
    void load()
  },
  { immediate: true }
)

onMounted(() => void loadContinue())
</script>

<template>
  <div class="page learning-list">
    <div class="page-header">
      <div>
        <h1 class="page-title">我的学习</h1>
        <p class="page-subtitle">
          共 <strong class="text-strong">{{ loading ? '—' : total }}</strong> 门已开通课程 · 当前筛选：{{ activeStatusLabel }}
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <section
      v-if="!continueLoading && continueLearning && hasContinue"
      class="continue-card surface"
      data-test="continue-learning"
    >
      <div class="continue-main">
        <span class="continue-badge">继续学习</span>
        <p class="continue-title">{{ continueLearning.title }}</p>
        <p class="muted continue-chapter">
          上次学到：{{ continueLearning.chapterTitle }}
          <span class="dot" aria-hidden="true">·</span>
          章节进度 {{ clampProgressPercent(continueLearning.chapterProgressPercent) }}%
          <span class="dot" aria-hidden="true">·</span>
          {{ formatDateTime(continueLearning.lastStudiedAt) }}
        </p>
        <el-progress
          :percentage="clampProgressPercent(continueLearning.courseProgressPercent)"
          :stroke-width="8"
          class="continue-progress"
        />
      </div>
      <el-button type="primary" :icon="Reading" @click="openCourseById(continueLearning.courseId)">
        继续学习
      </el-button>
    </section>

    <el-form class="filter-panel surface" :model="state" inline @submit.prevent="applyFilters">
      <el-form-item label="学习状态">
        <el-select v-model="state.status" placeholder="全部状态" class="status-select">
          <el-option
            v-for="item in LEARNING_STATUS_FILTER_OPTIONS"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">
        选择学习状态后查询，进度会保留最近一次学习结果。
      </span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="学习列表加载失败"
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
      description="还没有学习中的课程"
      data-test="learning-empty"
    >
      <p class="muted empty-hint">
        在课程详情页点击「开始学习」即可开通学习；免费课程可直接开学，付费课程需先完成购买。
      </p>
      <el-button type="primary" :icon="Reading" @click="goCourseSquare">去课程广场</el-button>
    </el-empty>

    <template v-else>
      <div class="learning-grid" aria-live="polite">
        <article
          v-for="course in courses"
          :key="course.courseId"
          class="learning-card"
          data-test="learning-card"
        >
          <div class="learning-card-head">
            <span class="course-mark" aria-hidden="true">{{ coverInitial(course) }}</span>
            <div class="course-heading">
              <h2 class="course-title">{{ course.title }}</h2>
              <p class="course-sub">
                {{ course.totalChapters }} 章，完成 {{ course.completedChapters }} 章
              </p>
            </div>
            <el-tag :type="statusOf(course).tagType" effect="plain" size="small">
              {{ statusOf(course).label }}
            </el-tag>
          </div>

          <div class="progress-heading">
            <span>学习进度</span>
            <strong>{{ progressOf(course) }}%</strong>
          </div>
          <el-progress
            :percentage="progressOf(course)"
            :stroke-width="8"
            :status="course.status === 'COMPLETED' ? 'success' : undefined"
          />

          <dl class="course-facts">
            <div>
              <dt>最近章节</dt>
              <dd>{{ course.lastChapterTitle || '尚未开始' }}</dd>
            </div>
            <div>
              <dt>最近学习</dt>
              <dd>{{ formatDateTime(course.lastStudiedAt) }}</dd>
            </div>
          </dl>

          <el-button
            class="course-action"
            type="primary"
            :plain="course.status === 'COMPLETED'"
            :icon="Reading"
            @click="openCourse(course)"
          >
            {{ courseActionLabel(course) }}
          </el-button>
        </article>
      </div>

      <div class="pagination-bar">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next, jumper"
          :total="total"
          :current-page="state.page"
          :page-size="state.pageSize"
          :page-sizes="[...PAGE_SIZE_OPTIONS]"
          :pager-count="7"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
        <span class="muted page-note">进度按章节学习情况汇总。</span>
      </div>
    </template>
  </div>
</template>

<style scoped>
.learning-list {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.continue-card {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 20px;
  border-color: var(--cl-border);
  border-left: 4px solid var(--cl-primary);
  background: var(--cl-surface);
}

.continue-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 6px;
}

.continue-badge {
  align-self: flex-start;
  padding: 2px 8px;
  border-radius: var(--cl-radius-sm);
  background: var(--cl-primary-soft);
  color: var(--cl-primary-dark);
  font-size: 12px;
  font-weight: 600;
}

.continue-title {
  color: var(--cl-ink);
  font-size: 18px;
  font-weight: 700;
}

.continue-chapter {
  font-size: 13px;
}

.continue-progress {
  max-width: 420px;
}

.filter-panel {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  padding: 16px 18px;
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

.state-panel {
  padding: 24px;
}

.empty-hint {
  margin-bottom: 14px;
  font-size: 13px;
}

.learning-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 16px;
}

.learning-card {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 14px;
  padding: 18px;
  border: 1px solid var(--cl-border);
  border-radius: var(--cl-radius-sm);
  background: var(--cl-surface);
  box-shadow: var(--cl-shadow-sm);
}

.learning-card-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.course-mark {
  display: grid;
  width: 42px;
  height: 42px;
  flex: 0 0 42px;
  place-items: center;
  border-radius: var(--cl-radius-sm);
  background: linear-gradient(135deg, var(--cl-primary-soft), var(--cl-accent-soft));
  color: var(--cl-primary);
  font-size: 18px;
  font-weight: 700;
}

.course-heading {
  min-width: 0;
  flex: 1;
}

.course-title {
  color: var(--cl-ink);
  font-size: 16px;
  font-weight: 700;
  line-height: 1.45;
}

.course-sub {
  margin-top: 3px;
  color: var(--cl-muted);
  font-size: 12px;
}

.progress-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  color: var(--cl-muted);
  font-size: 12px;
}

.progress-heading strong {
  color: var(--cl-primary);
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}

.course-facts {
  display: grid;
  gap: 8px;
  margin: 0;
  padding: 12px;
  border-radius: var(--cl-radius-sm);
  background: var(--cl-surface-subtle);
}

.course-facts > div {
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr);
  gap: 8px;
}

.course-facts dt {
  color: var(--cl-muted);
  font-size: 12px;
}

.course-facts dd {
  margin: 0;
  overflow-wrap: anywhere;
  color: var(--cl-text);
  font-size: 13px;
}

.course-action {
  width: 100%;
  min-height: 44px;
  margin-top: auto;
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

@media (max-width: 680px) {
  .continue-card {
    align-items: stretch;
  }

  .continue-card > :deep(.el-button) {
    width: 100%;
    min-height: 44px;
  }

  .continue-progress {
    max-width: none;
  }

  .filter-panel {
    align-items: stretch;
    flex-direction: column;
  }

  .status-select {
    width: 100%;
  }

  .learning-grid {
    grid-template-columns: 1fr;
  }

  .pagination-bar {
    align-items: flex-start;
    flex-direction: column;
  }

  .pagination-bar :deep(.el-pagination) {
    max-width: 100%;
    overflow-x: auto;
  }
}
</style>
