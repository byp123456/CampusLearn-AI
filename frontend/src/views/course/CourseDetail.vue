<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Lock, Reading, ShoppingCart, VideoPlay } from '@element-plus/icons-vue'

import { fetchCourseDetail } from '@/api/course'
import { fetchCourseDocuments } from '@/api/courseDocuments'
import { ApiError, toUserMessage } from '@/api/errors'
import { enrollCourse, fetchLearningCourseDetail } from '@/api/learning'
import type {
  CourseChapter,
  CourseDetail,
  CourseDocumentVO,
  LearningChapterProgress
} from '@/api/types'
import { COURSE_STATUS_META, DIFFICULTY_LABELS } from '@/config/courseOptions'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/datetime'
import { canPreviewInBrowser, fileKind, fileKindLabel, formatFileSize } from '@/utils/file'
import { notifyError, notifyInfo, notifySuccess, notifyWarning } from '@/utils/feedback'
import { describeLearningError } from '@/utils/learningErrors'
import { formatPrice } from '@/utils/money'
import RecommendSection from '@/components/recommend/RecommendSection.vue'

interface DetailError {
  title: string
  message: string
  traceId: string
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const course = ref<CourseDetail | null>(null)
const loading = ref(true)
const error = ref<DetailError | null>(null)

const documents = ref<CourseDocumentVO[]>([])
const documentsLoading = ref(false)

/** M1.7 学习入口：先 enroll 再跳转学习详情；3003 引导去购买，免费课直接开学。 */
const enrolled = ref(false)
const enrollmentKnown = ref(false)
const enrolling = ref(false)
/** M1.8 免费试看：当前展开的原生视频播放器章节 ID（同时只播放一个）。 */
const playingChapterId = ref<number | null>(null)
/**
 * 已开通学生：学习详情中的逐章进度（含全量 videoUrl）。
 *
 * MAJ-08/D-L-18：公开课程详情对非管理视角会裁剪非试看章节 videoUrl（服务端安全默认），
 * 已开通学生的全量视频地址必须从 `GET /learning/courses/{id}` 获取并按 chapterId 合并。
 */
const learningChapters = ref<Record<number, LearningChapterProgress>>({})

const courseId = computed(() => {
  const raw = Array.isArray(route.params.id) ? route.params.id[0] : route.params.id
  return Number(raw)
})

const statusMeta = computed(() => COURSE_STATUS_META[course.value?.status ?? 'DRAFT'] ?? COURSE_STATUS_META.DRAFT)
const difficultyLabel = computed(() => {
  const difficulty = course.value?.difficulty
  return difficulty ? (DIFFICULTY_LABELS[difficulty] ?? difficulty) : '—'
})
const isOnShelf = computed(() => course.value?.status === 'ON_SHELF')
/** 购买入口面向所有登录角色（教师/运营也可作为学习者购买，D-L-17）。 */
const purchasableRole = computed(() => auth.isAuthenticated)
const teacherName = computed(
  () => course.value?.teacher?.nickname || course.value?.teacherName || '讲师待定'
)
const chapters = computed(() =>
  [...(course.value?.chapters ?? [])].sort((left, right) => (left.sortOrder ?? 0) - (right.sortOrder ?? 0))
)
const tags = computed(() => (course.value?.tags ?? []).filter((tag) => tag.trim()))
const documentCount = computed(() => {
  const count = course.value?.documentSummary?.documentCount
  return typeof count === 'number' ? count : null
})
const coverInitial = computed(() => course.value?.title.trim().slice(0, 1).toUpperCase() || 'C')
const updatedAt = computed(() => formatDateTime(course.value?.updatedAt || course.value?.createdAt))
const learningButtonLabel = computed(() => {
  if (!auth.isAuthenticated) {
    return '登录后学习'
  }
  return enrolled.value ? '继续学习' : '开始学习'
})
const learningHint = computed(() => {
  if (!auth.isAuthenticated) {
    return '登录后可开通学习，进度由服务端按章节幂等合并。'
  }
  if (enrolled.value) {
    return '已开通学习，点击进入学习详情继续上次章节。'
  }
  if (enrollmentKnown.value) {
    return '你尚未开通该课程：免费课程可直接开学，付费课程需先完成购买。'
  }
  return '已上架课程可开通学习：免费课程直接开学，付费课程需先完成购买。'
})

/** 课程预览文档（M1.6）：公开接口，失败不阻塞课程详情展示。 */
async function loadDocuments(id: number): Promise<void> {
  documentsLoading.value = true
  try {
    const result = await fetchCourseDocuments(id)
    if (courseId.value === id) {
      documents.value = result
    }
  } catch {
    if (courseId.value === id) {
      documents.value = []
    }
  } finally {
    if (courseId.value === id) {
      documentsLoading.value = false
    }
  }
}

// ---------------------------------------------------------------------------
// M1.8 免费试看：试看章节可播放 videoUrl；非试看且未开通 → 锁定提示（去开通学习）
// ---------------------------------------------------------------------------

/** 章节是否锁定：非试看章节且未开通学习 → 仅展示锁定提示。 */
function chapterLocked(chapter: CourseChapter): boolean {
  return !chapter.freePreview && !enrolled.value
}

/**
 * 章节可播放的视频地址。
 *
 * 已开通学生优先使用学习详情中的全量 videoUrl（MAJ-08 服务端对公开详情裁剪非试看直链）；
 * 游客/未开通仅能拿到 freePreview 章节的公开 videoUrl。
 */
function chapterVideoUrl(chapter: CourseChapter): string | null {
  return learningChapters.value[chapter.chapterId]?.videoUrl ?? chapter.videoUrl ?? null
}

function chapterActionIcon(chapter: CourseChapter) {
  return chapterLocked(chapter) ? Lock : VideoPlay
}

function chapterActionLabel(chapter: CourseChapter): string {
  if (chapterLocked(chapter)) {
    return auth.isAuthenticated ? '去开通学习' : '登录后试看'
  }
  if (!chapterVideoUrl(chapter)) {
    return '暂无视频'
  }
  return playingChapterId.value === chapter.chapterId ? '收起播放' : '播放视频'
}

/**
 * 章节展开/收起试看视频。
 *
 * - 试看章节（或已开通）→ 原生 `<video controls>` 内联播放；
 * - 非试看且未开通 → 提示并走学习入口（enroll → 3003 时引导购买）。
 */
function toggleChapter(chapter: CourseChapter): void {
  if (chapterLocked(chapter)) {
    notifyWarning('该章节非免费试看：开通学习后可观看完整视频与查看全部资料')
    void handleLearning()
    return
  }
  if (!chapterVideoUrl(chapter)) {
    notifyInfo('该章节暂未上传课时视频')
    return
  }
  playingChapterId.value =
    playingChapterId.value === chapter.chapterId ? null : chapter.chapterId
}

function documentKindLabel(document: CourseDocumentVO): string {
  return fileKindLabel(fileKind(document.contentType, document.url))
}

/**
 * 探测学习档案是否存在：已开通 → 「继续学习」；3003 → 「开始学习」。
 *
 * 探测失败不影响课程详情展示（后端学习接口未就绪/网络异常时按未开通渲染）。
 */
async function probeEnrollment(id: number): Promise<void> {
  enrolled.value = false
  enrollmentKnown.value = false
  learningChapters.value = {}
  if (!auth.isAuthenticated) {
    return
  }
  try {
    const detail = await fetchLearningCourseDetail(id)
    if (courseId.value === id) {
      enrolled.value = true
      enrollmentKnown.value = true
      // 合并全量章节 videoUrl（公开详情已按 MAJ-08 裁剪非试看章节直链）
      const chapters: Record<number, LearningChapterProgress> = {}
      for (const chapter of detail.chapters ?? []) {
        chapters[chapter.chapterId] = chapter
      }
      learningChapters.value = chapters
    }
  } catch (error) {
    if (courseId.value !== id) {
      return
    }
    const info = describeLearningError(error)
    // 3003 表示未开通（正常展示「开始学习」）；其余错误（未就绪/网络）不打扰用户。
    enrollmentKnown.value = info.kind === 'ENTITLEMENT'
    enrolled.value = false
  }
}

/**
 * 学习入口（M1.7）：先 `POST /learning/courses/{courseId}/enroll`（幂等）再跳学习详情。
 *
 * - 免费课/已购买：开通成功直接开学；
 * - 3003 未购买：提示并引导去确认下单页；
 * - 学习接口未就绪：优雅提示，不影响课程详情与购买主流程。
 */
async function handleLearning(): Promise<void> {
  const current = course.value
  if (!current) {
    return
  }
  if (!auth.isAuthenticated) {
    notifyInfo('请先登录后再开始学习')
    router.push({ name: 'login', query: { redirect: route.fullPath } }).catch(() => undefined)
    return
  }
  if (!isOnShelf.value) {
    notifyWarning('课程未上架，暂不可开始学习')
    return
  }
  if (enrolling.value) {
    return
  }

  const wasEnrolled = enrolled.value
  enrolling.value = true
  try {
    await enrollCourse(current.courseId)
    enrolled.value = true
    enrollmentKnown.value = true
    notifySuccess(wasEnrolled ? '正在进入学习...' : '已开通学习，正在进入...')
    await router.push({ name: 'learning-detail', params: { courseId: current.courseId } })
  } catch (error) {
    const info = describeLearningError(error)
    if (info.kind === 'ENTITLEMENT') {
      notifyWarning(info.message)
      router.push({ name: 'checkout', params: { courseId: current.courseId } }).catch(() => undefined)
    } else if (info.kind === 'NOT_FOUND' || info.kind === 'OTHER' || info.kind === 'NETWORK') {
      notifyWarning(`学习功能暂不可用：${info.message}`)
    } else {
      notifyError(error)
    }
  } finally {
    enrolling.value = false
  }
}

function documentPreviewable(document: CourseDocumentVO): boolean {
  return canPreviewInBrowser(fileKind(document.contentType, document.url))
}

async function load(): Promise<void> {
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    loading.value = false
    course.value = null
    error.value = { title: '课程不存在', message: '课程链接无效，请返回课程中心重新选择。', traceId: '' }
    return
  }

  loading.value = true
  error.value = null
  course.value = null
  documents.value = []
  documentsLoading.value = false
  enrolled.value = false
  enrollmentKnown.value = false
  learningChapters.value = {}
  playingChapterId.value = null
  try {
    course.value = await fetchCourseDetail(id)
    void loadDocuments(id)
    if (course.value.status === 'ON_SHELF') {
      void probeEnrollment(id)
    }
  } catch (rawError) {
    const apiError = rawError instanceof ApiError ? rawError : null
    const code = apiError?.code
    if (code === 3001) {
      error.value = {
        title: '课程不存在',
        message: '该课程可能已被删除，或链接有误。',
        traceId: apiError?.traceId ?? ''
      }
    } else if (code === 3002) {
      error.value = {
        title: '课程未上架',
        message: '该课程当前未上架，暂时无法查看详情。',
        traceId: apiError?.traceId ?? ''
      }
    } else {
      error.value = {
        title: '课程加载失败',
        message: toUserMessage(rawError),
        traceId: apiError?.traceId ?? ''
      }
    }
  } finally {
    loading.value = false
  }
}

function handlePurchase(): void {
  if (!course.value) {
    return
  }
  if (!auth.isAuthenticated) {
    notifyInfo('请先登录后再购买课程')
    router
      .push({ name: 'login', query: { redirect: route.fullPath } })
      .catch(() => undefined)
    return
  }
  if (!isOnShelf.value) {
    notifyWarning('课程未上架，暂不可购买')
    return
  }

  // F6：跳转确认下单页（幂等键在该页生成）。
  router.push({ name: 'checkout', params: { courseId: course.value.courseId } }).catch(() => undefined)
}

function backToList(): void {
  router.push({ name: 'courses' }).catch(() => undefined)
}

watch(courseId, () => void load(), { immediate: true })
</script>

<template>
  <div class="page detail-page">
    <div v-if="loading" class="detail-skeleton surface">
      <el-skeleton animated :rows="12" />
    </div>

    <el-result
      v-else-if="error"
      class="state-panel surface"
      icon="warning"
      :title="error.title"
      :sub-title="error.message"
    >
      <template #extra>
        <p v-if="error.traceId" class="trace-hint">traceId：<code>{{ error.traceId }}</code></p>
        <div class="error-actions">
          <el-button @click="backToList">返回课程中心</el-button>
          <el-button type="primary" @click="load">重新加载</el-button>
        </div>
      </template>
    </el-result>

    <template v-else-if="course">
      <el-breadcrumb separator="/" class="crumbs">
        <el-breadcrumb-item :to="{ name: 'courses' }">课程中心</el-breadcrumb-item>
        <el-breadcrumb-item>{{ course.title }}</el-breadcrumb-item>
      </el-breadcrumb>

      <div class="detail-layout">
        <div class="detail-main">
          <section class="detail-hero surface">
            <div class="detail-cover">
              <img v-if="course.coverUrl" :src="course.coverUrl" :alt="course.title" />
              <span v-else class="cover-fallback" aria-hidden="true">{{ coverInitial }}</span>
            </div>

            <div class="detail-headline">
              <div class="headline-meta">
                <span class="category">{{ course.category }}</span>
                <span v-if="course.major" class="muted">· {{ course.major }}</span>
                <el-tag size="small" effect="plain" type="info">
                  {{ difficultyLabel }}
                </el-tag>
                <el-tag size="small" :type="statusMeta.tagType">{{ statusMeta.label }}</el-tag>
              </div>

              <h1 class="detail-title">{{ course.title }}</h1>

              <p class="detail-sub">
                {{ teacherName }}
                <span class="dot" aria-hidden="true">·</span>
                {{ course.studentCount }} 人在学
                <span class="dot" aria-hidden="true">·</span>
                更新于 {{ updatedAt }}
              </p>

              <div v-if="tags.length > 0" class="detail-tags">
                <el-tag v-for="tag in tags" :key="tag" size="small" effect="plain" round>{{ tag }}</el-tag>
              </div>

              <el-alert
                v-if="!isOnShelf"
                class="off-shelf-alert"
                type="warning"
                :closable="false"
                show-icon
                :title="`该课程当前为「${statusMeta.label}」状态，暂不可购买`"
              />
            </div>
          </section>

          <section class="detail-section surface">
            <h2 class="section-heading">课程简介</h2>
            <p v-if="course.description" class="description">{{ course.description }}</p>
            <el-empty v-else description="讲师暂未填写课程简介" :image-size="72" />
          </section>

          <section class="detail-section surface" data-test="course-chapters">
            <h2 class="section-heading">
              课程章节
              <span class="section-count">{{ chapters.length }}</span>
            </h2>
            <p class="muted chapter-hint">
              标有「试看」的章节可免费播放视频；未开通学习的非试看章节仅展示目录与锁定提示。
            </p>
            <ol v-if="chapters.length > 0" class="chapter-list">
              <li v-for="(chapter, index) in chapters" :key="chapter.chapterId" class="chapter-wrap">
                <div
                  class="chapter-item"
                  :class="{ 'is-locked': chapterLocked(chapter) }"
                  :data-test="`chapter-item-${chapter.chapterId}`"
                >
                  <span class="chapter-index">{{ String(index + 1).padStart(2, '0') }}</span>
                  <div class="chapter-main">
                    <div class="chapter-title-line">
                      <span class="chapter-title">{{ chapter.title }}</span>
                      <el-tag
                        v-if="chapter.freePreview"
                        type="warning"
                        effect="plain"
                        size="small"
                        data-test="free-preview-tag"
                      >
                        试看
                      </el-tag>
                      <el-tag v-if="chapterVideoUrl(chapter)" type="success" effect="plain" size="small">
                        视频
                      </el-tag>
                    </div>
                    <p v-if="chapterLocked(chapter)" class="muted chapter-lock-hint">
                      <el-icon><Lock /></el-icon>
                      非试看章节：开通学习后可观看完整视频与查看全部资料
                    </p>
                  </div>
                  <el-button
                    size="small"
                    :type="chapterLocked(chapter) ? 'warning' : 'primary'"
                    :plain="chapterLocked(chapter)"
                    :icon="chapterActionIcon(chapter)"
                    :disabled="!chapterLocked(chapter) && !chapterVideoUrl(chapter)"
                    :data-test="`chapter-action-${chapter.chapterId}`"
                    @click="toggleChapter(chapter)"
                  >
                    {{ chapterActionLabel(chapter) }}
                  </el-button>
                </div>
                <video
                  v-if="playingChapterId === chapter.chapterId && chapterVideoUrl(chapter)"
                  class="chapter-video"
                  :src="chapterVideoUrl(chapter) ?? undefined"
                  controls
                  autoplay
                  preload="metadata"
                  data-test="chapter-video-player"
                />
              </li>
            </ol>
            <el-empty v-else description="章节信息将在课程发布后同步" :image-size="72" />
          </section>

          <section
            v-if="documentsLoading || documents.length > 0"
            class="detail-section surface"
            data-test="course-documents"
          >
            <h2 class="section-heading">
              课程资料
              <span class="section-count">{{ documents.length }}</span>
            </h2>
            <p class="muted resource-hint">
              游客与未开通学习者仅能看到「试看」资料；开通学习后可在学习详情页查看全部课程资料。
              PDF / 文本可直接在浏览器预览；Word / PPT 需下载后查看（课程资料由授课教师上传）。
            </p>
            <div v-if="documentsLoading" class="resource-skeleton">
              <el-skeleton animated :rows="2" />
            </div>
            <ul v-else class="resource-list">
              <li
                v-for="document in documents"
                :key="document.documentId"
                class="resource-item"
              >
                <span class="resource-kind">{{ documentKindLabel(document) }}</span>
                <div class="resource-main">
                  <span class="resource-title">
                    {{ document.title }}
                    <el-tag
                      v-if="document.freePreview"
                      type="warning"
                      effect="plain"
                      size="small"
                      data-test="document-free-preview-tag"
                    >
                      试看
                    </el-tag>
                  </span>
                  <span class="muted resource-size">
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
          </section>

          <section v-if="documentCount !== null" class="detail-section surface">
            <h2 class="section-heading">配套知识库</h2>
            <p class="muted">
              已关联 {{ documentCount }} 篇课程文档；M2 开放 AI 答疑后将基于这些文档检索并返回引用来源。
            </p>
          </section>
        </div>

        <aside class="detail-aside">
          <div v-if="isOnShelf" class="learning-card surface" data-test="learning-entry">
            <p class="learning-label">学习入口</p>
            <p class="learning-title">{{ learningButtonLabel }}</p>
            <el-button
              class="learning-btn"
              type="primary"
              size="large"
              :icon="Reading"
              :loading="enrolling"
              data-test="learning-button"
              @click="handleLearning"
            >
              {{ learningButtonLabel }}
            </el-button>
            <p class="learning-hint">{{ learningHint }}</p>
          </div>

          <div class="purchase-card surface">
            <p class="purchase-label">课程价格</p>
            <p class="purchase-price">{{ formatPrice(course.priceCent) }}</p>
            <p class="purchase-note">金额由后端以「分」返回，前端仅做展示换算。</p>

            <el-button
              class="purchase-btn"
              type="primary"
              size="large"
              :disabled="!isOnShelf"
              :icon="ShoppingCart"
              @click="handlePurchase"
            >
              {{ auth.isAuthenticated ? '立即购买' : '登录后购买' }}
            </el-button>

            <el-alert
              v-if="!isOnShelf"
              class="purchase-alert"
              type="info"
              :closable="false"
              title="课程未上架，暂不可购买"
            />
            <p v-else-if="purchasableRole" class="stage-hint">
              下单后进入订单详情；local 环境可使用「模拟支付」完成支付。
            </p>
            <p v-else class="stage-hint">登录后即可购买课程。</p>

            <el-button text class="back-link" :icon="ArrowLeft" @click="backToList">继续浏览课程</el-button>

            <ul class="purchase-points">
              <li>章节结构与教师信息公开透明</li>
              <li>登录后可使用学习与答疑能力（M2）</li>
              <li>前端不保存支付信息，金额以服务端为准</li>
            </ul>
          </div>
        </aside>
      </div>

      <!-- M3 T3.9：底部「相关课程」（scene=COURSE_DETAIL，courseId=当前课程，limit 5）。
           未登录/失败/空结果组件自身静默不渲染，不改变详情页既有布局。 -->
      <RecommendSection scene="COURSE_DETAIL" :course-id="course.courseId" :limit="5" />
    </template>
  </div>
</template>

<style scoped>
.detail-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.crumbs {
  padding: 0 2px;
}

.detail-skeleton {
  padding: 24px;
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

.detail-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 20px;
  align-items: start;
}

.detail-main {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.detail-hero {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 22px;
  padding: 20px;
}

.detail-cover {
  display: grid;
  min-height: 168px;
  place-items: center;
  overflow: hidden;
  border-radius: 14px;
  background: linear-gradient(135deg, #dbeafe, #ede9fe);
}

.detail-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.cover-fallback {
  font-size: 54px;
  font-weight: 800;
  background: linear-gradient(135deg, #3b82f6, #8b5cf6);
  background-clip: text;
  -webkit-background-clip: text;
  color: transparent;
}

.detail-headline {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.headline-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  color: var(--cl-muted);
  font-size: 12px;
}

.headline-meta .category {
  color: var(--cl-primary);
  font-weight: 600;
}

.detail-title {
  color: var(--cl-ink);
  font-size: clamp(22px, 2.4vw, 28px);
  font-weight: 800;
  letter-spacing: -0.02em;
  line-height: 1.3;
}

.detail-sub {
  color: var(--cl-muted);
  font-size: 13px;
}

.dot {
  margin: 0 4px;
  opacity: 0.6;
}

.detail-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.off-shelf-alert {
  margin-top: 2px;
}

.detail-section {
  padding: 22px 24px;
}

.section-heading {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  color: var(--cl-ink);
  font-size: 17px;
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

.description {
  color: var(--cl-text);
  font-size: 14px;
  line-height: 1.85;
  white-space: pre-line;
}

.chapter-hint {
  margin-bottom: 12px;
  font-size: 12px;
  line-height: 1.7;
}

.chapter-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chapter-wrap {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chapter-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding: 11px 14px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: #fbfdff;
}

.chapter-item.is-locked {
  background: #f8fafc;
}

.chapter-index {
  color: var(--cl-primary);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
}

.chapter-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 4px;
}

.chapter-title-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.chapter-title {
  color: var(--cl-text);
  font-size: 14px;
}

.chapter-lock-hint {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
}

.chapter-video {
  width: 100%;
  max-height: 420px;
  border-radius: 10px;
  background: #0f172a;
}

.resource-hint {
  margin-bottom: 10px;
  font-size: 12px;
  line-height: 1.7;
}

.resource-skeleton {
  padding: 8px 0;
}

.resource-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.resource-item {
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

.resource-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 2px;
}

.resource-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  overflow: hidden;
  color: var(--cl-ink);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.resource-size {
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

.detail-aside {
  position: sticky;
  top: 90px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.learning-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 20px 22px;
  border-color: #bfdbfe;
  background: linear-gradient(135deg, #eff6ff, #f5f3ff);
}

.learning-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.learning-title {
  color: var(--cl-ink);
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.01em;
}

.learning-btn {
  width: 100%;
  margin-top: 2px;
}

.learning-hint {
  color: var(--cl-muted);
  font-size: 11px;
  line-height: 1.7;
}

.purchase-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 22px;
}

.purchase-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.purchase-price {
  color: #dc2626;
  font-size: 34px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
  line-height: 1.1;
}

.purchase-note {
  color: var(--cl-muted);
  font-size: 11px;
}

.purchase-btn {
  width: 100%;
  margin-top: 6px;
}

.purchase-alert {
  margin-top: 2px;
}

.stage-hint {
  color: var(--cl-muted);
  font-size: 11px;
}

.back-link {
  align-self: flex-start;
  margin-top: 2px;
}

.purchase-points {
  display: grid;
  gap: 6px;
  margin-top: 10px;
  padding-top: 12px;
  border-top: 1px dashed var(--cl-border);
  color: var(--cl-muted);
  font-size: 12px;
}

.purchase-points li::before {
  content: '·';
  margin-right: 6px;
  color: var(--cl-primary);
}

@media (max-width: 1000px) {
  .detail-layout {
    grid-template-columns: 1fr;
  }

  .detail-aside {
    position: static;
  }
}

@media (max-width: 760px) {
  .detail-hero {
    grid-template-columns: 1fr;
  }

  .detail-cover {
    min-height: 150px;
  }
}
</style>

