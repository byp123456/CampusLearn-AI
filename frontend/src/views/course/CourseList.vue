<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { RefreshLeft, Search } from '@element-plus/icons-vue'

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
        <p class="hero-eyebrow">COURSE CATALOG</p>
        <h1>找到下一门想学的课</h1>
        <p class="hero-desc">
          按分类、专业、难度与价格区间筛选校园课程；筛选条件会同步到地址栏，可刷新或分享复现。
        </p>
      </div>
      <div class="hero-stats" aria-live="polite">
        <div class="stat">
          <span class="stat-value">{{ loading ? '—' : total }}</span>
          <span class="stat-label">门课程</span>
        </div>
        <div class="stat">
          <span class="stat-value">{{ state.page }}</span>
          <span class="stat-label">当前页</span>
        </div>
      </div>
    </section>

    <!-- M3 T3.9：登录用户「为你推荐」（scene=HOME，limit 5）。未登录/失败/空结果组件自身静默不渲染。 -->
    <RecommendSection scene="HOME" :limit="5" />

    <el-form class="filter-panel surface" :model="state" label-position="top" @submit.prevent="applyFilters">
      <div class="filter-grid">
        <el-form-item label="关键词">
          <el-input
            v-model="state.keyword"
            :prefix-icon="Search"
            placeholder="课程名称 / 标签"
            maxlength="64"
            clearable
            @keyup.enter="applyFilters"
          />
        </el-form-item>
        <el-form-item label="分类">
          <el-input v-model="state.category" placeholder="如：编程开发" maxlength="32" clearable />
        </el-form-item>
        <el-form-item label="专业">
          <el-input v-model="state.major" placeholder="如：计算机科学与技术" maxlength="64" clearable />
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

      <div class="filter-actions">
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button :icon="RefreshLeft" @click="resetFilters">重置</el-button>
        <span class="filter-note">
          分类与专业按课程库实际取值填写；难度/排序为契约枚举（§4.1），价格提交时由元换算为分。
        </span>
      </div>
    </el-form>

    <div class="result-bar">
      <span v-if="loading" class="muted">课程加载中…</span>
      <span v-else-if="errorText" class="muted">加载失败</span>
      <span v-else>
        共 <strong class="text-strong">{{ total }}</strong> 门课程
        <span v-if="filtersActive" class="muted">· 已应用筛选</span>
      </span>
      <span class="muted">第 {{ state.page }} 页 · 每页 {{ state.pageSize }} 门</span>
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
      <p class="muted empty-hint">试试减少筛选条件，或清空后重新浏览。</p>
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
  gap: 18px;
}

.course-hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  padding: 26px 30px;
  border-radius: var(--cl-radius-lg);
  color: #e0e7ff;
  background:
    radial-gradient(circle at 12% 12%, rgb(124 58 237 / 42%), transparent 40%),
    radial-gradient(circle at 88% 90%, rgb(37 99 235 / 46%), transparent 46%),
    linear-gradient(135deg, #0f172a, #1e1b4b);
  box-shadow: var(--cl-shadow-sm);
}

.hero-eyebrow {
  color: #93c5fd;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.16em;
}

.hero-copy h1 {
  margin-top: 8px;
  color: #fff;
  font-size: clamp(24px, 3vw, 32px);
  font-weight: 800;
  letter-spacing: -0.02em;
}

.hero-desc {
  max-width: 560px;
  margin-top: 8px;
  color: rgb(224 231 255 / 78%);
  font-size: 13px;
}

.hero-stats {
  display: flex;
  gap: 22px;
}

.stat {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  line-height: 1.1;
}

.stat-value {
  color: #fff;
  font-size: 28px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.stat-label {
  margin-top: 4px;
  color: rgb(224 231 255 / 66%);
  font-size: 11px;
}

.filter-panel {
  padding: 20px 22px 16px;
}

.filter-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 0 16px;
}

.filter-grid :deep(.el-form-item) {
  margin-bottom: 14px;
}

.filter-grid :deep(.el-form-item__label) {
  padding-bottom: 4px;
  color: var(--cl-muted);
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

.filter-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding-top: 4px;
  border-top: 1px dashed var(--cl-border);
}

.filter-note {
  margin-left: auto;
  color: var(--cl-muted);
  font-size: 11px;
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
  grid-template-columns: repeat(auto-fill, minmax(248px, 1fr));
  gap: 18px;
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
    flex-direction: column;
    align-items: flex-start;
    padding: 22px;
  }

  .hero-stats {
    align-self: stretch;
    justify-content: flex-start;
  }

  .stat {
    align-items: flex-start;
  }

  .filter-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .filter-note {
    margin-left: 0;
    width: 100%;
  }
}

@media (max-width: 520px) {
  .filter-grid {
    grid-template-columns: 1fr;
  }
}
</style>
