<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Refresh, Search, Upload } from '@element-plus/icons-vue'

import { ApiError } from '@/api/errors'
import {
  fetchLearningCourseDetail,
  fetchLearningCourseDocuments,
  fetchLearningRecords,
  reportChapterProgress
} from '@/api/learning'
import type {
  CourseDocumentVO,
  LearningChapterProgress,
  LearningCourseDetail,
  LearningProgressResult,
  LearningRecord,
  PageResult
} from '@/api/types'
import {
  LEARNING_RECORD_TYPE_OPTIONS,
  learningRecordTypeMeta,
  learningStatusMeta
} from '@/config/learningOptions'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import {
  canPreviewInBrowser,
  fileKind,
  fileKindLabel,
  formatFileSize
} from '@/utils/file'
import { describeLearningError, type LearningErrorInfo } from '@/utils/learningErrors'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import {
  buildLearningRecordsApiParams,
  createDefaultLearningRecordQuery,
  type LearningRecordQueryState
} from './learningQuery'
import {
  buildProgressPayload,
  clampProgressPercent,
  formatStudyDuration,
  pickChapterForLearning,
  ProgressReportThrottle,
  throttleHintMessage
} from './learningProgress'

/**
 * M1.7 学习详情（`/learning/:courseId`）：
 *
 * - 课程级进度 + 章节目录/逐章进度（`GET /learning/courses/{courseId}`）；
 * - 章节选择器 + 底部「学习进度」模拟面板：滑块百分比 + 模拟时长 → 上报（`PUT .../progress`）；
 *   `eventId` 用 UUID，防止学习记录重复；同一章节 30s 内重复上报走前端节流（服务端为准）；
 * - 上报成功用响应中的 chapter/course 快照刷新页面进度；3003 引导去购买，429 提示稍后再试；
 * - 学习记录 Tab（`GET .../records`）：类型筛选 + 分页。
 */

const route = useRoute()
const router = useRouter()

const courseId = computed(() => {
  const raw = Array.isArray(route.params.courseId) ? route.params.courseId[0] : route.params.courseId
  return Number(raw)
})

const detail = ref<LearningCourseDetail | null>(null)
const loading = ref(true)
const loadError = ref<LearningErrorInfo | null>(null)

const selectedChapterId = ref<number | null>(null)
const progressForm = reactive<{ percent: number; durationSec: number }>({ percent: 0, durationSec: 60 })
const reporting = ref(false)
const reportError = ref<LearningErrorInfo | null>(null)
const throttle = new ProgressReportThrottle()

const activeTab = ref<'chapters' | 'documents' | 'records'>('chapters')

const recordState = reactive<LearningRecordQueryState>(createDefaultLearningRecordQuery())
const recordResult = ref<PageResult<LearningRecord> | null>(null)
const recordsLoading = ref(false)
const recordsError = ref('')
const recordsTraceId = ref('')

/** M1.8：已开通学习的完整课程资料（`GET /learning/courses/{id}/documents`，含非试看文档）。 */
const documents = ref<CourseDocumentVO[]>([])
const documentsLoading = ref(false)
const documentsError = ref('')
const documentsTraceId = ref('')

let recordSeq = 0
let documentsSeq = 0

const chapters = computed(() =>
  [...(detail.value?.chapters ?? [])].sort((left, right) => left.sortOrder - right.sortOrder)
)
const selectedChapter = computed(
  () => chapters.value.find((chapter) => chapter.chapterId === selectedChapterId.value) ?? null
)
const coursePercent = computed(() => clampProgressPercent(detail.value?.progressPercent ?? 0))
const courseStatusMeta = computed(() => learningStatusMeta(detail.value?.status))
const records = computed(() => recordResult.value?.records ?? [])
const recordsTotal = computed(() => recordResult.value?.total ?? 0)
const maxRecordPage = computed(() => maxPageFor(recordState.pageSize))
const selectedChapterVideoUrl = computed(() => selectedChapter.value?.videoUrl ?? '')

const reportAlertType = computed<'error' | 'warning' | 'info'>(() => {
  if (!reportError.value) {
    return 'info'
  }
  if (reportError.value.kind === 'ENTITLEMENT' || reportError.value.kind === 'RATE_LIMIT') {
    return 'warning'
  }
  return 'error'
})

const reportErrorHint = computed(() => {
  switch (reportError.value?.kind) {
    case 'ENTITLEMENT':
      return '该课程尚未开通学习：付费课程请先购买，免费课程可在课程详情页直接开始学习。'
    case 'RATE_LIMIT':
      return '进度上报限流（120 次/分钟），请稍后再试；重复进度会被服务端合并，不会倒退。'
    case 'FORBIDDEN':
      return '无权上报该课程的学习进度。'
    case 'NETWORK':
      return '网络异常，请检查网络连接后重试。'
    default:
      return '上报失败，请稍后重试；服务端可能已合并部分进度。'
  }
})

function backToList(): void {
  void router.push({ name: 'learning' })
}

function goCourseDetail(): void {
  void router.push({ name: 'course-detail', params: { id: courseId.value } })
}

function goLogin(): void {
  void router.push({ name: 'login', query: { redirect: route.fullPath } })
}

function applySelectedChapter(chapter: LearningChapterProgress | null | undefined): void {
  progressForm.percent = clampProgressPercent(chapter?.progressPercent ?? 0)
  progressForm.durationSec = 60
}

function selectChapter(chapterId: number | null): void {
  selectedChapterId.value = chapterId
  applySelectedChapter(selectedChapter.value)
}

function handleChapterSelect(value: unknown): void {
  selectChapter(typeof value === 'number' ? value : null)
}

function chapterStatusMeta(chapter: LearningChapterProgress) {
  return learningStatusMeta(chapter.status)
}

/** 用上报响应中的 chapter/course 快照刷新页面（服务端返回合并后的最新状态）。 */
function mergeProgressResult(result: LearningProgressResult): void {
  const current = detail.value
  if (!current) {
    return
  }
  const updatedChapters = current.chapters.map((chapter) =>
    chapter.chapterId === result.chapter.chapterId
      ? {
          ...chapter,
          progressPercent: result.chapter.progressPercent,
          status: result.chapter.status,
          lastPositionSec: result.chapter.lastPositionSec,
          lastStudiedAt: result.chapter.lastStudiedAt ?? chapter.lastStudiedAt,
          completedAt: result.chapter.completedAt ?? chapter.completedAt
        }
      : chapter
  )
  detail.value = {
    ...current,
    completedChapters: result.course.completedChapters,
    totalChapters: result.course.totalChapters,
    progressPercent: result.course.progressPercent,
    status: result.course.status,
    completedAt: result.course.completedAt ?? current.completedAt,
    lastChapterId: result.chapter.chapterId,
    lastStudiedAt: result.chapter.lastStudiedAt ?? current.lastStudiedAt,
    chapters: updatedChapters
  }
}

async function submitProgress(): Promise<void> {
  const current = detail.value
  const chapter = selectedChapter.value
  if (!current || !chapter || reporting.value) {
    return
  }

  const now = Date.now()
  const remaining = throttle.remainingMs(chapter.chapterId, now)
  if (remaining > 0) {
    // 写放大治理：前端只提示/节流，是否落库以服务端合并窗口为准。
    notifyWarning(throttleHintMessage(remaining))
    return
  }

  reporting.value = true
  reportError.value = null
  try {
    const payload = buildProgressPayload({
      progressPercent: progressForm.percent,
      durationSec: progressForm.durationSec
    })
    const result = await reportChapterProgress(current.courseId, chapter.chapterId, payload)
    throttle.markReported(chapter.chapterId)
    mergeProgressResult(result)
    // 以服务端合并后的值为准回填滑块（客户端提交更低百分比时服务端会保持旧值）。
    progressForm.percent = clampProgressPercent(result.chapter.progressPercent)
    if (result.course.status === 'COMPLETED') {
      notifySuccess('课程已全部完成（完成状态由服务端推导，不可回退）')
    } else if (result.chapter.status === 'COMPLETED') {
      notifySuccess('章节已标记完成（服务端推导），课程进度已更新')
    } else {
      notifySuccess('学习进度已上报（服务端按只增不减合并）')
    }
  } catch (error) {
    const info = describeLearningError(error)
    reportError.value = info
    if (info.kind === 'ENTITLEMENT' || info.kind === 'RATE_LIMIT') {
      notifyWarning(info.message)
    } else {
      notifyError(error)
    }
  } finally {
    reporting.value = false
  }
}

async function loadRecords(): Promise<void> {
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    return
  }
  const seq = ++recordSeq
  recordsLoading.value = true
  recordsError.value = ''
  recordsTraceId.value = ''
  try {
    const page = await fetchLearningRecords(id, buildLearningRecordsApiParams(recordState))
    if (seq !== recordSeq || courseId.value !== id) {
      return
    }
    recordResult.value = page
  } catch (error) {
    if (seq !== recordSeq || courseId.value !== id) {
      return
    }
    recordResult.value = null
    recordsError.value = describeLearningError(error).message
    recordsTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    if (seq === recordSeq) {
      recordsLoading.value = false
    }
  }
}

function documentKindLabel(document: CourseDocumentVO): string {
  return fileKindLabel(fileKind(document.contentType, document.url))
}

function documentPreviewable(document: CourseDocumentVO): boolean {
  return canPreviewInBrowser(fileKind(document.contentType, document.url))
}

/** M1.8：已开通学习的完整资料列表（含非试看文档；3003 时展示可重试空态）。 */
async function loadDocuments(): Promise<void> {
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    return
  }
  const seq = ++documentsSeq
  documentsLoading.value = true
  documentsError.value = ''
  documentsTraceId.value = ''
  try {
    const list = await fetchLearningCourseDocuments(id)
    if (seq !== documentsSeq || courseId.value !== id) {
      return
    }
    documents.value = list
  } catch (error) {
    if (seq !== documentsSeq || courseId.value !== id) {
      return
    }
    documents.value = []
    documentsError.value = describeLearningError(error).message
    documentsTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    if (seq === documentsSeq) {
      documentsLoading.value = false
    }
  }
}

function applyRecordFilters(): void {
  recordState.page = 1
  void loadRecords()
}

function resetRecordFilters(): void {
  Object.assign(recordState, createDefaultLearningRecordQuery())
  void loadRecords()
}

function handleRecordPageChange(page: number): void {
  if (page === recordState.page) {
    return
  }
  if (page > maxRecordPage.value) {
    notifyWarning(`按每页 ${recordState.pageSize} 条计算，最多可查看第 ${maxRecordPage.value} 页`)
    return
  }
  recordState.page = page
  void loadRecords()
}

function handleRecordSizeChange(size: number): void {
  if (size === recordState.pageSize) {
    return
  }
  recordState.pageSize = size
  recordState.page = 1
  void loadRecords()
}

async function load(): Promise<void> {
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    loading.value = false
    detail.value = null
    loadError.value = {
      code: 0,
      kind: 'NOT_FOUND',
      message: '学习链接无效，请返回我的学习重新选择课程。',
      action: 'BACK'
    }
    return
  }

  loading.value = true
  loadError.value = null
  detail.value = null
  selectedChapterId.value = null
  reportError.value = null
  recordResult.value = null
  recordsError.value = ''
  recordsTraceId.value = ''
  documents.value = []
  documentsError.value = ''
  documentsTraceId.value = ''
  throttle.reset()

  try {
    const data = await fetchLearningCourseDetail(id)
    if (courseId.value !== id) {
      return
    }
    detail.value = data
    selectChapter(pickChapterForLearning(data.chapters ?? [], data.lastChapterId))
    void loadRecords()
    void loadDocuments()
  } catch (error) {
    if (courseId.value !== id) {
      return
    }
    loadError.value = describeLearningError(error)
  } finally {
    if (courseId.value === id) {
      loading.value = false
    }
  }
}

watch(courseId, () => void load(), { immediate: true })
</script>

<template>
  <div class="page learning-detail">
    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="10" />
    </div>

    <el-result
      v-else-if="loadError && loadError.kind === 'ENTITLEMENT'"
      class="state-panel surface"
      icon="warning"
      title="尚未开通该课程"
      :sub-title="loadError.message"
      data-test="learning-not-entitled"
    >
      <template #extra>
        <p class="muted entitlement-hint">
          付费课程需先完成购买；免费课程可在课程详情页直接开始学习。
        </p>
        <div class="error-actions">
          <el-button :icon="ArrowLeft" @click="backToList">返回我的学习</el-button>
          <el-button type="primary" @click="goCourseDetail">去课程详情开通</el-button>
        </div>
      </template>
    </el-result>

    <el-result
      v-else-if="loadError"
      class="state-panel surface"
      icon="error"
      title="学习详情加载失败"
      :sub-title="loadError.message"
    >
      <template #extra>
        <p v-if="loadError.traceId" class="trace-hint">traceId：<code>{{ loadError.traceId }}</code></p>
        <div class="error-actions">
          <el-button :icon="ArrowLeft" @click="backToList">返回我的学习</el-button>
          <el-button type="primary" @click="load">重新加载</el-button>
        </div>
      </template>
    </el-result>

    <template v-else-if="detail">
      <el-breadcrumb separator="/" class="crumbs">
        <el-breadcrumb-item :to="{ name: 'learning' }">我的学习</el-breadcrumb-item>
        <el-breadcrumb-item>{{ detail.title }}</el-breadcrumb-item>
      </el-breadcrumb>

      <section class="hero surface">
        <div class="hero-top">
          <div class="hero-headline">
            <div class="hero-meta">
              <el-tag :type="courseStatusMeta.tagType" effect="plain" size="small">
                {{ courseStatusMeta.label }}
              </el-tag>
              <span class="muted">
                完成 {{ detail.completedChapters }}/{{ detail.totalChapters }} 章
                <span class="dot" aria-hidden="true">·</span>
                最近学习 {{ formatDateTime(detail.lastStudiedAt) }}
              </span>
            </div>
            <h1 class="hero-title">{{ detail.title }}</h1>
            <p class="muted hero-sub">进度由服务端按章节百分比加权平均；只前进不后退，完成状态不可回退。</p>
          </div>
          <div class="hero-actions">
            <el-button :icon="ArrowLeft" @click="backToList">返回我的学习</el-button>
            <el-button text type="primary" @click="goCourseDetail">课程详情</el-button>
          </div>
        </div>

        <div class="hero-progress">
          <div class="progress-label">
            <span class="muted">课程进度</span>
            <strong class="progress-value">{{ coursePercent }}%</strong>
          </div>
          <el-progress :percentage="coursePercent" :stroke-width="10" :show-text="false" />
          <p v-if="detail.status === 'COMPLETED'" class="muted completed-hint">
            课程已完成（服务端推导的终态，重复上报或新增章节都不会回退）。
          </p>
        </div>
      </section>

      <el-tabs v-model="activeTab" class="detail-tabs surface">
        <el-tab-pane label="章节目录" name="chapters">
          <div class="tab-body">
            <section class="chapter-section">
              <h2 class="section-heading">
                章节目录
                <span class="section-count">{{ chapters.length }}</span>
              </h2>
              <ul v-if="chapters.length > 0" class="chapter-list">
                <li v-for="(chapter, index) in chapters" :key="chapter.chapterId">
                  <button
                    type="button"
                    class="chapter-row"
                    :class="{ 'is-active': chapter.chapterId === selectedChapterId }"
                    :data-test="`chapter-row-${chapter.chapterId}`"
                    @click="selectChapter(chapter.chapterId)"
                  >
                    <span class="chapter-index">{{ String(index + 1).padStart(2, '0') }}</span>
                    <span class="chapter-main">
                      <span class="chapter-title-line">
                        <span class="chapter-title">{{ chapter.title }}</span>
                        <el-tag
                          v-if="chapter.freePreview"
                          type="warning"
                          effect="plain"
                          size="small"
                          data-test="chapter-free-preview-tag"
                        >
                          试看
                        </el-tag>
                        <el-tag v-if="chapter.videoUrl" type="info" effect="plain" size="small">视频</el-tag>
                        <el-tag :type="chapterStatusMeta(chapter).tagType" effect="plain" size="small">
                          {{ chapterStatusMeta(chapter).label }}
                        </el-tag>
                      </span>
                      <el-progress
                        :percentage="clampProgressPercent(chapter.progressPercent)"
                        :stroke-width="6"
                      />
                      <span class="muted chapter-sub">
                        最近学习 {{ formatDateTime(chapter.lastStudiedAt) }}
                        <span class="dot" aria-hidden="true">·</span>
                        上次位置 {{ chapter.lastPositionSec }} 秒
                      </span>
                    </span>
                  </button>
                </li>
              </ul>
              <el-empty v-else description="课程暂无章节" :image-size="72" />
            </section>

            <section
              v-if="selectedChapter"
              class="video-section surface"
              data-test="chapter-video-panel"
            >
              <div class="panel-head">
                <h2 class="section-heading">课时视频</h2>
                <p class="muted panel-note">
                  当前章节：{{ selectedChapter.title }}
                  <template v-if="selectedChapter.freePreview"> · 免费试看章节</template>
                </p>
              </div>
              <video
                v-if="selectedChapterVideoUrl"
                class="course-video"
                :src="selectedChapterVideoUrl"
                controls
                preload="metadata"
                data-test="learning-video-player"
              />
              <el-empty v-else description="该章节暂未上传课时视频" :image-size="60" />
            </section>

            <section class="progress-panel surface" data-test="progress-panel">
              <div class="panel-head">
                <h2 class="section-heading">学习进度（模拟上报）</h2>
                <p class="muted panel-note">
                  服务端幂等：百分比取「旧值/新值」最大值；同一章节 30 秒内重复上报，前端不再打接口，只提示稍后再试。
                </p>
              </div>

              <el-form :model="progressForm" label-width="128px" class="progress-form">
                <el-form-item label="选择章节">
                  <el-select
                    :model-value="selectedChapterId ?? undefined"
                    placeholder="课程暂无章节"
                    :disabled="chapters.length === 0"
                    class="chapter-select"
                    data-test="chapter-select"
                    @update:model-value="handleChapterSelect"
                  >
                    <el-option
                      v-for="chapter in chapters"
                      :key="chapter.chapterId"
                      :label="chapter.title"
                      :value="chapter.chapterId"
                    />
                  </el-select>
                </el-form-item>

                <el-form-item label="进度百分比">
                  <div class="slider-wrap">
                    <el-slider
                      v-model="progressForm.percent"
                      :min="0"
                      :max="100"
                      :step="1"
                      :disabled="!selectedChapter"
                      class="percent-slider"
                      data-test="progress-slider"
                    />
                    <span class="slider-value">{{ progressForm.percent }}%</span>
                  </div>
                </el-form-item>

                <el-form-item label="模拟学习时长">
                  <el-input-number
                    v-model="progressForm.durationSec"
                    :min="0"
                    :max="3600"
                    :step="30"
                    :disabled="!selectedChapter"
                    data-test="duration-input"
                  />
                  <span class="muted unit-hint">秒（单次上限 3600 秒；服务端会累计并截断异常值）</span>
                </el-form-item>

                <el-form-item>
                  <el-button
                    type="primary"
                    :icon="Upload"
                    :loading="reporting"
                    :disabled="!selectedChapter"
                    data-test="report-button"
                    @click="submitProgress"
                  >
                    上报学习进度
                  </el-button>
                  <el-button :disabled="!selectedChapter" @click="selectChapter(selectedChapterId)">
                    重置为服务端进度
                  </el-button>
                </el-form-item>
              </el-form>

              <el-alert
                v-if="reportError"
                class="report-alert"
                :type="reportAlertType"
                :closable="false"
                show-icon
                :title="reportError.message"
                data-test="report-error"
              >
                <p class="report-error-hint">{{ reportErrorHint }}</p>
                <el-button
                  v-if="reportError.action === 'PURCHASE'"
                  size="small"
                  type="primary"
                  @click="goCourseDetail"
                >
                  去购买课程
                </el-button>
                <el-button v-if="reportError.action === 'LOGIN'" size="small" @click="goLogin">
                  去登录
                </el-button>
              </el-alert>
            </section>
          </div>
        </el-tab-pane>

        <el-tab-pane label="课程资料" name="documents">
          <div class="tab-body" data-test="documents-pane">
            <div class="records-toolbar">
              <h2 class="section-heading">
                课程资料
                <span class="section-count">{{ documents.length }}</span>
              </h2>
              <el-button :icon="Refresh" :loading="documentsLoading" @click="loadDocuments">
                刷新资料
              </el-button>
              <span class="muted records-total">
                已开通学习：可见全部资料（含非试看文档），接口 <code>GET /learning/courses/{{ courseId }}/documents</code>
              </span>
            </div>

            <div v-if="documentsLoading" class="record-state">
              <el-skeleton animated :rows="3" />
            </div>

            <el-result
              v-else-if="documentsError"
              class="state-panel"
              icon="warning"
              title="课程资料加载失败"
              :sub-title="documentsError"
            >
              <template #extra>
                <p v-if="documentsTraceId" class="trace-hint">traceId：<code>{{ documentsTraceId }}</code></p>
                <el-button type="primary" @click="loadDocuments">重新加载</el-button>
              </template>
            </el-result>

            <el-empty
              v-else-if="documents.length === 0"
              description="课程暂无资料"
              :image-size="72"
              data-test="documents-empty"
            />

            <ul v-else class="document-list">
              <li
                v-for="document in documents"
                :key="document.documentId"
                class="document-item"
                :data-test="`document-item-${document.documentId}`"
              >
                <span class="resource-kind">{{ documentKindLabel(document) }}</span>
                <div class="document-main">
                  <span class="document-title">
                    {{ document.title }}
                    <el-tag
                      v-if="document.freePreview"
                      type="warning"
                      effect="plain"
                      size="small"
                    >
                      试看
                    </el-tag>
                  </span>
                  <span class="muted document-meta">
                    {{ formatFileSize(document.sizeBytes) }} ·
                    {{ documentPreviewable(document) ? '浏览器可预览' : '下载后查看' }}
                  </span>
                </div>
                <a
                  class="resource-open"
                  :href="document.url"
                  target="_blank"
                  rel="noopener noreferrer"
                  :aria-label="`${documentPreviewable(document) ? '预览' : '下载'}课程资料：${document.title}`"
                >
                  {{ documentPreviewable(document) ? '打开预览' : '下载资料' }}
                </a>
              </li>
            </ul>
          </div>
        </el-tab-pane>

        <el-tab-pane label="学习记录" name="records">
          <div class="tab-body" data-test="records-pane">
            <div class="records-toolbar">
              <el-select
                v-model="recordState.recordType"
                placeholder="全部记录类型"
                clearable
                class="record-type-select"
                data-test="record-type-select"
              >
                <el-option
                  v-for="option in LEARNING_RECORD_TYPE_OPTIONS"
                  :key="option.value"
                  :label="option.label"
                  :value="option.value"
                />
              </el-select>
              <el-button type="primary" :icon="Search" @click="applyRecordFilters">查询</el-button>
              <el-button @click="resetRecordFilters">重置</el-button>
              <el-button :icon="Refresh" :loading="recordsLoading" @click="loadRecords">刷新</el-button>
              <span class="muted records-total">
                共 <strong class="text-strong">{{ recordsLoading ? '—' : recordsTotal }}</strong> 条记录
              </span>
            </div>

            <div v-if="recordsLoading" class="record-state">
              <el-skeleton animated :rows="4" />
            </div>

            <el-result
              v-else-if="recordsError"
              class="state-panel"
              icon="error"
              title="学习记录加载失败"
              :sub-title="recordsError"
            >
              <template #extra>
                <p v-if="recordsTraceId" class="trace-hint">traceId：<code>{{ recordsTraceId }}</code></p>
                <el-button type="primary" @click="loadRecords">重新加载</el-button>
              </template>
            </el-result>

            <el-empty
              v-else-if="records.length === 0"
              description="暂无学习记录"
              :image-size="72"
              data-test="records-empty"
            >
              <p class="muted record-empty-hint">
                上报章节进度后会在这里生成学习记录（START / PROGRESS / COMPLETE）。
              </p>
            </el-empty>

            <template v-else>
              <el-table :data="records" stripe class="records-table">
                <el-table-column label="时间" width="170">
                  <template #default="{ row }">
                    <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="章节" min-width="200">
                  <template #default="{ row }">
                    <span class="record-chapter">{{ row.chapterTitle || `章节 #${row.chapterId}` }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="类型" width="110" align="center">
                  <template #default="{ row }">
                    <el-tag :type="learningRecordTypeMeta(row.recordType).tagType" effect="plain" size="small">
                      {{ learningRecordTypeMeta(row.recordType).label }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="进度" width="100" align="right">
                  <template #default="{ row }">
                    {{ clampProgressPercent(row.progressPercent) }}%
                  </template>
                </el-table-column>
                <el-table-column label="学习时长" width="120" align="right">
                  <template #default="{ row }">
                    {{ formatStudyDuration(row.durationSec) }}
                  </template>
                </el-table-column>
              </el-table>

              <div class="pagination-bar">
                <el-pagination
                  background
                  layout="total, sizes, prev, pager, next"
                  :total="recordsTotal"
                  :current-page="recordState.page"
                  :page-size="recordState.pageSize"
                  :page-sizes="[...PAGE_SIZE_OPTIONS]"
                  :pager-count="7"
                  @current-change="handleRecordPageChange"
                  @size-change="handleRecordSizeChange"
                />
                <span class="muted page-note">学习记录只增不删；同一 eventId 重复上报只落一条。</span>
              </div>
            </template>
          </div>
        </el-tab-pane>
      </el-tabs>
    </template>
  </div>
</template>

<style scoped>
.learning-detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.crumbs {
  padding: 0 2px;
}

.state-panel {
  padding: 24px;
}

.error-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
  margin-top: 8px;
}

.entitlement-hint {
  font-size: 13px;
}

.hero {
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding: 22px 24px;
}

.hero-top {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.hero-headline {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 8px;
}

.hero-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}

.hero-title {
  color: var(--cl-ink);
  font-size: clamp(22px, 2.4vw, 28px);
  font-weight: 800;
  letter-spacing: -0.02em;
  line-height: 1.3;
}

.hero-sub {
  font-size: 12px;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.hero-progress {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.progress-label {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
}

.progress-value {
  color: var(--cl-primary);
  font-size: 20px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.completed-hint {
  margin-top: 4px;
  font-size: 12px;
}

.dot {
  margin: 0 4px;
  opacity: 0.6;
}

.detail-tabs {
  padding: 6px 18px 18px;
}

.tab-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 12px 2px 2px;
}

.section-heading {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--cl-ink);
  font-size: 16px;
  font-weight: 700;
}

.section-count {
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--cl-primary-soft);
  color: var(--cl-primary);
  font-size: 11px;
  font-weight: 600;
}

.chapter-section {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chapter-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chapter-row {
  display: flex;
  width: 100%;
  align-items: flex-start;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--cl-border);
  border-radius: 12px;
  background: #fbfdff;
  cursor: pointer;
  text-align: left;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, background 0.15s ease;
}

.chapter-row:hover {
  border-color: var(--el-color-primary-light-5);
  box-shadow: var(--cl-shadow-sm);
}

.chapter-row.is-active {
  border-color: var(--el-color-primary-light-3);
  background: var(--cl-primary-soft);
}

.chapter-index {
  color: var(--cl-primary);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
  line-height: 1.8;
}

.chapter-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 6px;
}

.chapter-title-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.chapter-title {
  color: var(--cl-ink);
  font-size: 14px;
  font-weight: 600;
}

.chapter-sub {
  font-size: 11px;
}

.progress-panel {
  padding: 18px 20px;
  border-color: #dbeafe;
  background: linear-gradient(140deg, #f8fbff, #fbfaff);
}

.panel-head {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 12px;
}

.panel-note {
  font-size: 12px;
  line-height: 1.7;
}

.progress-form :deep(.el-form-item) {
  margin-bottom: 14px;
}

.chapter-select {
  width: min(420px, 100%);
}

.slider-wrap {
  display: flex;
  align-items: center;
  gap: 16px;
  width: min(520px, 100%);
}

.percent-slider {
  flex: 1;
}

.slider-value {
  min-width: 44px;
  color: var(--cl-primary);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.unit-hint {
  margin-left: 10px;
  font-size: 12px;
}

.report-alert {
  margin-top: 6px;
}

.report-error-hint {
  margin: 4px 0 8px;
  font-size: 12px;
}

.video-section {
  padding: 18px 20px;
}

.course-video {
  width: 100%;
  max-height: 440px;
  margin-top: 10px;
  border-radius: 10px;
  background: #0f172a;
}

.document-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.document-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding: 11px 14px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: #fbfdff;
}

.resource-kind {
  flex: 0 0 auto;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--cl-primary-soft);
  color: var(--cl-primary);
  font-size: 11px;
  font-weight: 600;
}

.document-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 2px;
}

.document-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  overflow: hidden;
  color: var(--cl-ink);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.document-meta {
  font-size: 11px;
}

.resource-open {
  flex: 0 0 auto;
  color: var(--cl-primary);
  font-size: 13px;
  font-weight: 600;
}

.resource-open:hover {
  text-decoration: underline;
}

.records-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.record-type-select {
  width: 170px;
}

.records-total {
  margin-left: auto;
  font-size: 12px;
}

.record-state {
  padding: 12px 0;
}

.record-chapter {
  color: var(--cl-ink);
  font-weight: 500;
}

.record-empty-hint {
  font-size: 12px;
}

.records-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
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
  .hero-top {
    flex-direction: column;
  }

  .records-total {
    margin-left: 0;
  }
}
</style>
