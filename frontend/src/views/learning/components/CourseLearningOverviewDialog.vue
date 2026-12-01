<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Refresh } from '@element-plus/icons-vue'

import { fetchCourseLearningOverview } from '@/api/learning'
import { ApiError } from '@/api/errors'
import type { CourseLearningOverview } from '@/api/types'
import { describeLearningError } from '@/utils/learningErrors'
import { clampProgressPercent } from '../learningProgress'

/**
 * 课程学习概览弹窗（P1，`GET /courses/{courseId}/learning/overview`）。
 *
 * 权限：TEACHER 本人课程 / OPERATOR / ADMIN；越权 2002。
 * P1 接口可能尚未就绪：失败时展示「暂不可用」空态 + 重试，不阻塞课程管理主流程。
 */

const props = defineProps<{
  modelValue: boolean
  courseId: number | null
  courseTitle?: string
}>()

const emit = defineEmits<{ (event: 'update:modelValue', value: boolean): void }>()

const overview = ref<CourseLearningOverview | null>(null)
const loading = ref(false)
const errorText = ref('')
const traceId = ref('')
let requestSeq = 0

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const title = computed(() =>
  props.courseTitle ? `学习概览 · ${props.courseTitle}` : '课程学习概览'
)

async function load(): Promise<void> {
  const id = props.courseId
  if (!id || id <= 0) {
    overview.value = null
    errorText.value = '缺少课程信息，无法加载学习概览'
    traceId.value = ''
    return
  }
  const seq = ++requestSeq
  loading.value = true
  errorText.value = ''
  traceId.value = ''
  try {
    const data = await fetchCourseLearningOverview(id)
    if (seq !== requestSeq) {
      return
    }
    overview.value = data
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }
    overview.value = null
    errorText.value = describeLearningError(error).message
    traceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

watch(
  () => [props.modelValue, props.courseId] as const,
  ([open]) => {
    if (open) {
      void load()
    }
  }
)
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="560px" data-test="learning-overview-dialog">
    <div v-if="loading" class="overview-loading">
      <el-skeleton animated :rows="4" />
    </div>

    <el-empty
      v-else-if="errorText"
      :image-size="72"
      description="学习概览暂不可用（P1）"
      data-test="learning-overview-unavailable"
    >
      <p class="muted unavailable-hint">{{ errorText }}</p>
      <p class="muted unavailable-hint">
        P1 接口可能尚未就绪；该入口不影响课程管理与学习主流程。
      </p>
      <el-button type="primary" :icon="Refresh" @click="load">重试</el-button>
    </el-empty>

    <div v-else-if="overview" class="overview-body" data-test="learning-overview-content">
      <div class="stat-grid">
        <div class="stat-card">
          <span class="stat-label">学习人数</span>
          <strong class="stat-value">{{ overview.learnerCount }}</strong>
        </div>
        <div class="stat-card">
          <span class="stat-label">完成人数</span>
          <strong class="stat-value">{{ overview.completedLearnerCount }}</strong>
        </div>
        <div class="stat-card">
          <span class="stat-label">近 7 天活跃</span>
          <strong class="stat-value">{{ overview.last7dActiveLearnerCount }}</strong>
        </div>
      </div>

      <div class="rate-block">
        <div class="rate-label">
          <span class="muted">课程完成率</span>
          <strong>{{ clampProgressPercent(overview.completionRatePercent) }}%</strong>
        </div>
        <el-progress
          :percentage="clampProgressPercent(overview.completionRatePercent)"
          :stroke-width="8"
        />
      </div>

      <div class="rate-block">
        <div class="rate-label">
          <span class="muted">平均学习进度</span>
          <strong>{{ clampProgressPercent(overview.averageProgressPercent) }}%</strong>
        </div>
        <el-progress
          :percentage="clampProgressPercent(overview.averageProgressPercent)"
          :stroke-width="8"
          status="success"
        />
      </div>

      <p class="muted overview-note">
        统计口径：以学习档案为分母、服务端推导的完成状态为准；学习数据仅本人可见，此处只展示聚合指标。
      </p>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.overview-loading {
  padding: 8px 0;
}

.unavailable-hint {
  margin-bottom: 8px;
  font-size: 12px;
}

.overview-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.stat-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border: 1px solid var(--cl-border);
  border-radius: 12px;
  background: #f8fafc;
}

.stat-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.stat-value {
  color: var(--cl-ink);
  font-size: 22px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}

.rate-block {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.rate-label {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  font-size: 12px;
}

.rate-label strong {
  color: var(--cl-primary);
  font-size: 14px;
  font-variant-numeric: tabular-nums;
}

.overview-note {
  font-size: 12px;
  line-height: 1.7;
}
</style>
