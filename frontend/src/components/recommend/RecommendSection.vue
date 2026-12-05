<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'

import {
  getRecommendations,
  type RecommendationItem,
  type RecommendationResult,
  type RecommendScene
} from '@/api/recommend'
import { useAuthStore } from '@/stores/auth'
import { formatPrice } from '@/utils/money'
import { RecommendEventQueue } from '@/utils/recommendEvents'

/**
 * M3 T3.9 推荐区块（课程中心「为你推荐」/ 课程详情「相关课程」，D-M3-07）。
 *
 * 降级约定（推荐是旁路能力，绝不阻塞主页面）：
 * - 未登录（无 token）→ **不请求、不渲染**；
 * - 请求失败/空结果 → 静默隐藏，不弹错误、不占位；
 * - 曝光：数据渲染后按顺序上报 `EXPOSURE`（position 1-based，eventId 客户端 UUID）；
 * - 点击卡片：先上报 `CLICK`（含 position），再由 router-link 跳转课程详情；
 * - 上报失败静默（见 `RecommendEventQueue`），同一次渲染不重复上报曝光。
 */

const props = withDefaults(
  defineProps<{
    /** §7.1 场景：课程中心 HOME / 课程详情 COURSE_DETAIL（LEARNING 预留） */
    scene: RecommendScene
    /** 详情场景必填：当前课程 ID（返回中会剔除当前课程） */
    courseId?: number
    /** 拉取条数，默认 5（契约 ≤10，API 层收敛） */
    limit?: number
  }>(),
  { limit: 5 }
)

/** 理由类型 → 短标签（未知类型兜底展示原值，不因脏数据崩溃）。 */
const REASON_TYPE_LABELS: Readonly<Record<string, string>> = {
  RULE_TAG: '标签匹配',
  RULE_HOT: '热门',
  SIMILAR_COURSE: '相似课程',
  ITEM_CF: '相似推荐',
  LLM_EXPLAIN: 'AI 推荐'
}

const auth = useAuthStore()

const items = ref<RecommendationItem[]>([])
const explainText = ref('')

const queue = new RecommendEventQueue()
let requestSeq = 0
let exposureSignature = ''
let disposed = false

const isHome = computed(() => props.scene === 'HOME')
const heading = computed(() => (isHome.value ? '为你推荐' : '相关课程'))
const eyebrow = computed(() => (isHome.value ? 'PERSONALIZED FOR YOU' : 'RELATED COURSES'))
const hint = computed(() =>
  isHome.value
    ? '基于你的专业、兴趣与学习行为生成，点击卡片查看课程详情。'
    : '根据当前课程的分类、标签与学习情况推荐，点击卡片查看详情。'
)
const visible = computed(() => !disposed && items.value.length > 0)

function isValidCourseId(value: number | undefined): value is number {
  return typeof value === 'number' && Number.isInteger(value) && value > 0
}

function reasonLabel(item: RecommendationItem): string {
  return REASON_TYPE_LABELS[item.reasonType] ?? '推荐'
}

function coverInitial(item: RecommendationItem): string {
  return item.title.trim().slice(0, 1).toUpperCase() || 'C'
}

function detailTarget(item: RecommendationItem) {
  return { name: 'course-detail', params: { id: item.courseId } }
}

/** 剔除非法项、当前课程与重复课程（后端已排除，前端再做一次防御）。 */
function normalizeItems(result: RecommendationResult): RecommendationItem[] {
  const seen = new Set<number>()
  const normalized: RecommendationItem[] = []
  for (const item of result.items ?? []) {
    if (!item || !isValidCourseId(item.courseId)) {
      continue
    }
    if (props.scene === 'COURSE_DETAIL' && item.courseId === props.courseId) {
      continue
    }
    if (seen.has(item.courseId)) {
      continue
    }
    seen.add(item.courseId)
    normalized.push(item)
  }
  return normalized
}

async function load(): Promise<void> {
  const seq = ++requestSeq
  if (!auth.isAuthenticated) {
    // D-M3-07：未登录不请求推荐（不产生无效 401，也不渲染区块）。
    items.value = []
    explainText.value = ''
    exposureSignature = ''
    return
  }
  const scene = props.scene
  if (scene === 'COURSE_DETAIL' && !isValidCourseId(props.courseId)) {
    items.value = []
    explainText.value = ''
    exposureSignature = ''
    return
  }
  try {
    const result = await getRecommendations({
      scene,
      courseId: scene === 'COURSE_DETAIL' ? props.courseId : undefined,
      limit: props.limit
    })
    if (seq !== requestSeq || disposed) {
      return
    }
    items.value = normalizeItems(result)
    explainText.value = result.explainAvailable ? (result.explainText?.trim() ?? '') : ''
    void reportExposures()
  } catch {
    if (seq !== requestSeq || disposed) {
      return
    }
    // 失败静默隐藏：推荐失败不影响课程列表/详情主流程（AC-M3-08 错误态不白屏）。
    items.value = []
    explainText.value = ''
  }
}

/** 数据渲染到 DOM 后上报曝光；同一数据快照只上报一次（避免重复曝光）。 */
async function reportExposures(): Promise<void> {
  const scene = props.scene
  const courseIds = items.value.map((item) => item.courseId)
  if (courseIds.length === 0) {
    return
  }
  const signature = `${scene}:${props.courseId ?? ''}:${courseIds.join(',')}`
  if (signature === exposureSignature) {
    return
  }
  exposureSignature = signature
  await nextTick()
  if (disposed) {
    return
  }
  // 等待渲染期间数据已被新请求替换：交给新快照上报，避免曝光错位。
  if (items.value.map((item) => item.courseId).join(',') !== courseIds.join(',')) {
    return
  }
  queue.reportExposures(scene, courseIds)
}

function handleItemClick(item: RecommendationItem, position: number): void {
  queue.reportClick(props.scene, item.courseId, position)
}

watch(
  [() => props.scene, () => props.courseId, () => props.limit, () => auth.isAuthenticated],
  () => void load(),
  { immediate: true }
)

onBeforeUnmount(() => {
  disposed = true
  queue.dispose()
})
</script>

<template>
  <section
    v-if="visible"
    class="recommend-section surface"
    :data-scene="scene"
    data-test="recommend-section"
  >
    <header class="recommend-head">
      <div class="recommend-heading">
        <p class="recommend-eyebrow">{{ eyebrow }}</p>
        <h2 class="recommend-title">{{ heading }}</h2>
      </div>
      <p class="recommend-hint">{{ hint }}</p>
    </header>

    <div class="recommend-grid">
      <router-link
        v-for="(item, index) in items"
        :key="item.courseId"
        class="recommend-card"
        :to="detailTarget(item)"
        :aria-label="`查看推荐课程：${item.title}`"
        :data-course-id="item.courseId"
        data-test="recommend-item"
        @click="handleItemClick(item, index + 1)"
      >
        <div class="recommend-cover">
          <img v-if="item.coverUrl" :src="item.coverUrl" :alt="item.title" loading="lazy" />
          <span v-else class="recommend-cover-fallback" aria-hidden="true">
            {{ coverInitial(item) }}
          </span>
        </div>

        <div class="recommend-body">
          <h3 class="recommend-item-title">{{ item.title }}</h3>
          <p class="recommend-reason">
            <el-tag size="small" effect="plain" type="info">{{ reasonLabel(item) }}</el-tag>
            <span class="recommend-reason-text">{{ item.reason }}</span>
          </p>
          <p class="recommend-price">{{ formatPrice(item.priceCent) }}</p>
        </div>
      </router-link>
    </div>

    <p v-if="explainText" class="recommend-explain" data-test="recommend-explain">
      {{ explainText }}
    </p>
  </section>
</template>

<style scoped>
.recommend-section {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 20px 22px 22px;
}

.recommend-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.recommend-eyebrow {
  color: var(--cl-primary);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.16em;
}

.recommend-title {
  margin-top: 4px;
  color: var(--cl-ink);
  font-size: 19px;
  font-weight: 700;
  letter-spacing: 0;
}

.recommend-hint {
  max-width: 460px;
  color: var(--cl-muted);
  font-size: 12px;
}

.recommend-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
  gap: 14px;
}

.recommend-card {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid var(--cl-border);
  border-radius: var(--cl-radius-sm);
  background: var(--cl-surface);
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
}

.recommend-card:hover {
  transform: translateY(-2px);
  border-color: var(--cl-border-strong);
  box-shadow: var(--cl-shadow-sm);
}

.recommend-card:focus-visible {
  outline: 2px solid var(--cl-focus);
  outline-offset: 2px;
}

.recommend-cover {
  display: grid;
  height: 96px;
  place-items: center;
  overflow: hidden;
  background: linear-gradient(135deg, var(--cl-primary-soft), var(--cl-accent-soft));
}

.recommend-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.22s ease;
}

.recommend-card:hover .recommend-cover img {
  transform: scale(1.02);
}

.recommend-cover-fallback {
  font-size: 30px;
  font-weight: 700;
  -webkit-background-clip: text;
  color: var(--cl-primary);
}

.recommend-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px 14px;
}

.recommend-item-title {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  color: var(--cl-ink);
  font-size: 14px;
  font-weight: 700;
  line-height: 1.4;
}

.recommend-reason {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  color: var(--cl-muted);
  font-size: 11px;
  line-height: 1.5;
}

.recommend-reason :deep(.el-tag) {
  flex: 0 0 auto;
}

.recommend-reason-text {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.recommend-price {
  margin-top: auto;
  color: var(--cl-danger);
  font-size: 16px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.recommend-explain {
  color: var(--cl-muted);
  font-size: 11px;
}

@media (max-width: 760px) {
  .recommend-section {
    padding: 16px;
  }

  .recommend-grid {
    grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  }
}

@media (prefers-reduced-motion: reduce) {
  .recommend-card,
  .recommend-cover img {
    transition: none;
  }
}
</style>
