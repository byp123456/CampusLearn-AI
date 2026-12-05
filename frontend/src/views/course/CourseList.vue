<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Filter, RefreshLeft, Search } from '@element-plus/icons-vue'

import { ApiError, toUserMessage } from '@/api/errors'
import { fetchCourses } from '@/api/course'
import { PAGE_DEPTH_LIMIT, type CourseSummary, type PageResult } from '@/api/types'
import { DIFFICULTY_OPTIONS, SORT_OPTIONS } from '@/config/courseOptions'
import { notifyWarning } from '@/utils/feedback'
import RecommendSection from '@/components/recommend/RecommendSection.vue'
import CourseCard from './components/CourseCard.vue'
import {
  buildCourseApiParams,
  buildCourseQuery,
  createDefaultCourseQuery,
  hasActiveFilters,
  PAGE_SIZE_OPTIONS,
  parseCourseQuery,
  priceRangeIssue,
  type CourseListQueryState
} from './courseQuery'

const route = useRoute()
const router = useRouter()

const state = reactive<CourseListQueryState>(createDefaultCourseQuery())
const result = ref<PageResult<CourseSummary> | null>(null)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')
const filtersExpanded = ref(false)

let requestSeq = 0

const courses = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && courses.value.length === 0)
const filtersActive = computed(() => hasActiveFilters(state))
/** 契约 §1.5 深翻页限制：page * pageSize <= 10000，超出后端返回 1002。 */
const maxPage = computed(() => Math.max(1, Math.floor(PAGE_DEPTH_LIMIT / state.pageSize)))

async function load(): Promise<void> {
  const seq = ++requestSeq
  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    const page = await fetchCourses(buildCourseApiParams(state))
    if (seq !== requestSeq) {
      return
    }
    result.value = page
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }
    result.value = null
    errorText.value = toUserMessage(error)
    errorTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

/** 同步 URL；地址未变化时直接刷新（用户重复点击“查询”）。 */
function navigate(next: CourseListQueryState): void {
  const targetQuery = buildCourseQuery(next)
  const currentQuery = buildCourseQuery(parseCourseQuery(route.query))
  if (JSON.stringify(targetQuery) === JSON.stringify(currentQuery)) {
    void load()
    return
  }
  router.push({ name: 'courses', query: targetQuery }).catch(() => undefined)
}

function applyFilters(): void {
  const issue = priceRangeIssue(state)
  if (issue) {
    notifyWarning(issue)
    return
  }
  state.page = 1
  navigate(state)
}

function resetFilters(): void {
  Object.assign(state, createDefaultCourseQuery())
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

watch(
  () => route.query,
  (query) => {
    Object.assign(state, parseCourseQuery(query))
    void load()
  },
  { immediate: true }
)
</script>

<template>
  <div class="page course-list">
    <section class="course-hero">
      <div class="hero-copy">
        <p class="hero-eyebrow">校园课程</p>
        <h1>找到下一门想学的课</h1>
        <p class="hero-desc">
          按课程名称、专业、难度和价格筛选，找到适合当前学习阶段的内容。
        </p>
      </div>
      <div class="hero-stats" aria-live="polite">
        <div class="stat">
          <span class="stat-value">{{ loading ? '—' : total }}</span>
          <span class="stat-label">门课程</span>
        </div>
        <div class="stat">
          <span class="stat-value">{{ state.page }}</span>
          <span class="stat-label">页</span>
        </div>
      </div>
    </section>

    <!-- M3 T3.9：登录用户「为你推荐」（scene=HOME，limit 5）。未登录/失败/空结果组件自身静默不渲染。 -->
    <RecommendSection scene="HOME" :limit="5" />

    <el-form class="filter-panel surface" :model="state" label-position="top" @submit.prevent="applyFilters">
      <div class="filter-primary">
        <el-form-item class="keyword-item" label="搜索课程">
          <el-input
            v-model="state.keyword"
            :prefix-icon="Search"
            placeholder="输入课程名称或标签"
            maxlength="64"
            clearable
            @keyup.enter="applyFilters"
          />
        </el-form-item>
        <div class="filter-primary-actions">
          <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
          <el-button :icon="RefreshLeft" @click="resetFilters">重置</el-button>
          <el-button
            class="filter-toggle"
            plain
            :icon="Filter"
            native-type="button"
            aria-controls="course-filter-grid"
            :aria-expanded="filtersExpanded"
            @click="filtersExpanded = !filtersExpanded"
          >
            {{ filtersExpanded ? '收起筛选' : '更多筛选' }}
          </el-button>
        </div>
      </div>

      <div
        id="course-filter-grid"
        class="filter-grid"
        :class="{ 'is-open': filtersExpanded }"
      >
        <el-form-item label="分类">
          <el-input v-model="state.category" placeholder="例如：编程开发" maxlength="32" clearable />
        </el-form-item>
        <el-form-item label="专业">
          <el-input v-model="state.major" placeholder="例如：计算机科学与技术" maxlength="64" clearable />
        </el-form-item>
        <el-form-item label="难度">
          <el-select v-model="state.difficulty" placeholder="全部难度" clearable>
            <el-option v-for="item in DIFFICULTY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="价格区间（元）" class="price-item">
          <div class="price-range">
            <el-input v-model="state.minPriceYuan" placeholder="最低" inputmode="decimal" clearable />
            <span class="price-sep" aria-hidden="true">—</span>
            <el-input v-model="state.maxPriceYuan" placeholder="最高" inputmode="decimal" clearable />
          </div>
        </el-form-item>
        <el-form-item label="排序">
          <el-select v-model="state.sort">
            <el-option v-for="item in SORT_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
      </div>

      <p class="filter-note">
        {{ filtersActive ? '当前已应用筛选，可随时重置。' : '按热门、最新或价格排序，快速缩小课程范围。' }}
      </p>
    </el-form>

    <div class="result-bar" aria-live="polite">
      <span v-if="loading" class="muted">加载中</span>
      <span v-else-if="errorText" class="muted">加载失败</span>
      <span v-else>
        共 <strong class="text-strong">{{ total }}</strong> 门课程
        <span v-if="filtersActive" class="muted">，已应用筛选</span>
      </span>
      <span class="muted">第 {{ state.page }} 页，每页 {{ state.pageSize }} 门</span>
    </div>

    <div v-if="loading" class="course-grid" aria-busy="true" aria-label="课程加载中">
      <div v-for="index in 6" :key="index" class="skeleton-card surface">
        <el-skeleton animated :rows="4" />
      </div>
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="课程加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="empty" class="state-panel surface" description="没有找到符合条件的课程">
      <p class="muted empty-hint">减少筛选条件后重新查询，也可以查看全部课程。</p>
      <el-button type="primary" plain @click="resetFilters">清空筛选</el-button>
    </el-empty>

    <div v-else class="course-grid">
      <CourseCard v-for="course in courses" :key="course.courseId" :course="course" />
    </div>

    <div v-if="!loading && !errorText && total > 0" class="pagination-bar">
      <el-pagination
        background
        layout="total, sizes, prev, pager, next, jumper"
        :total="total"
        :current-page="state.page"
        :page-size="state.pageSize"
        :page-sizes="[...PAGE_SIZE_OPTIONS]"
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </div>
  </div>
</template>

<style scoped>
.course-list {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.course-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 24px 26px;
  border: 1px solid var(--cl-border);
  border-radius: var(--cl-radius-lg);
  background: var(--cl-surface);
  box-shadow: var(--cl-shadow-sm);
}

.hero-eyebrow {
  color: var(--cl-primary);
  font-size: 12px;
  font-weight: 700;
}

.hero-copy h1 {
  margin-top: 6px;
  color: var(--cl-ink);
  font-size: 30px;
  font-weight: 700;
  letter-spacing: 0;
  line-height: 1.3;
}

.hero-desc {
  max-width: 560px;
  margin-top: 8px;
  color: var(--cl-muted);
  font-size: 14px;
}

.hero-stats {
  display: grid;
  flex: 0 0 auto;
  grid-template-columns: repeat(2, minmax(88px, 1fr));
  gap: 8px;
}

.stat {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 96px;
  padding: 12px 14px;
  border-left: 2px solid var(--cl-primary);
  background: var(--cl-primary-soft);
  line-height: 1.15;
}

.stat-value {
  color: var(--cl-primary-dark);
  font-size: 26px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.stat-label {
  margin-top: 4px;
  color: var(--cl-muted);
  font-size: 12px;
}

.filter-panel {
  padding: 20px;
}

.filter-primary {
  display: flex;
  align-items: flex-end;
  gap: 12px;
}

.keyword-item {
  min-width: 0;
  flex: 1;
  margin-bottom: 16px;
}

.filter-primary-actions {
  display: flex;
  flex: 0 0 auto;
  flex-wrap: wrap;
  gap: 8px;
  padding-bottom: 16px;
}

.filter-primary-actions :deep(.el-button) {
  min-height: 44px;
  margin: 0;
}

.filter-toggle {
  display: none;
}

.filter-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 0 16px;
  padding-top: 16px;
  border-top: 1px solid var(--cl-border);
}

.filter-grid :deep(.el-form-item) {
  margin-bottom: 12px;
}

.filter-grid :deep(.el-form-item__label) {
  padding-bottom: 4px;
  color: var(--cl-text);
  font-size: 12px;
  font-weight: 600;
}

.filter-grid :deep(.el-select) {
  width: 100%;
}

.price-range {
  display: flex;
  align-items: center;
  gap: 6px;
}

.price-sep {
  color: var(--cl-muted);
}

.filter-note {
  color: var(--cl-muted);
  font-size: 12px;
}

.result-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 2px;
  color: var(--cl-text);
  font-size: 13px;
}

.course-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: 16px;
}

.skeleton-card {
  padding: 16px;
  min-height: 280px;
}

.state-panel {
  padding: 24px;
}

.empty-hint {
  margin: -4px 0 16px;
  font-size: 13px;
}

.pagination-bar {
  display: flex;
  justify-content: center;
  padding: 8px 0 12px;
  overflow-x: auto;
}

@media (max-width: 1100px) {
  .filter-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .course-hero {
    align-items: flex-start;
    flex-direction: column;
    padding: 20px;
  }

  .hero-stats {
    width: 100%;
    align-self: stretch;
  }

  .stat {
    min-width: 0;
    align-items: flex-start;
  }

  .filter-primary {
    align-items: stretch;
    flex-direction: column;
    gap: 0;
  }

  .filter-primary-actions {
    display: grid;
    grid-template-columns: 1fr 1fr;
    padding-bottom: 0;
  }

  .filter-toggle {
    display: inline-flex;
    grid-column: 1 / -1;
  }

  .filter-grid {
    display: none;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    margin-top: 16px;
  }

  .filter-grid.is-open {
    display: grid;
  }

  .filter-note {
    margin-top: 12px;
  }
}

@media (max-width: 520px) {
  .hero-copy h1 {
    font-size: 25px;
  }

  .hero-stats {
    grid-template-columns: 1fr 1fr;
  }

  .filter-grid {
    grid-template-columns: 1fr;
  }

  .result-bar {
    align-items: flex-start;
    flex-direction: column;
    gap: 2px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .stat {
    transition: none;
  }
}
</style>
