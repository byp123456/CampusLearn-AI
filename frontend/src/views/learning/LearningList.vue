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
        筛选与分页同步到地址栏；进度由服务端按章节单调合并（只前进不后退）。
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
      <div class="surface table-wrap">
        <el-table :data="courses" stripe class="learning-table">
          <el-table-column label="课程" min-width="240">
            <template #default="{ row }">
              <div class="course-cell">
                <span class="course-title">{{ row.title }}</span>
                <span class="muted course-sub">
                  {{ row.totalChapters }} 章 · 完成 {{ row.completedChapters }} 章
                  <template v-if="row.lastChapterTitle">
                    <span class="dot" aria-hidden="true">·</span>
                    最近：{{ row.lastChapterTitle }}
                  </template>
                </span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="学习进度" min-width="200">
            <template #default="{ row }">
              <el-progress :percentage="progressOf(row)" :stroke-width="8" />
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="statusOf(row).tagType" effect="plain" size="small">
                {{ statusOf(row).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="最近学习" width="170">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.lastStudiedAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="openCourse(row)">
                {{ row.status === 'COMPLETED' ? '回看课程' : row.status === 'IN_PROGRESS' ? '继续学习' : '开始学习' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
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
        <span class="muted page-note">进度按各章节百分比加权平均（服务端口径）。</span>
      </div>
    </template>
  </div>
</template>

<style scoped>
.learning-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.continue-card {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 22px;
  border-color: #bfdbfe;
  background: linear-gradient(120deg, #eff6ff, #f5f3ff);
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
  padding: 1px 9px;
  border-radius: 999px;
  background: var(--cl-primary);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
}

.continue-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.continue-chapter {
  font-size: 12px;
}

.continue-progress {
  max-width: 420px;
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

.state-panel {
  padding: 24px;
}

.empty-hint {
  margin-bottom: 14px;
  font-size: 12px;
}

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.learning-table :deep(th.el-table__cell) {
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

.course-sub {
  font-size: 11px;
}

.dot {
  margin: 0 4px;
  opacity: 0.6;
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
