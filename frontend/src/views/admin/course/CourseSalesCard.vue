<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh, User } from '@element-plus/icons-vue'

import { fetchCourseSalesStats } from '@/api/courseSales'
import { ApiError } from '@/api/errors'
import type { CourseSalesStats } from '@/api/types'
import { formatPrice } from '@/utils/money'
import CourseLearningOverviewDialog from '@/views/learning/components/CourseLearningOverviewDialog.vue'

/**
 * 管理端课程编辑页「销售与学习」卡片（M1.8，D-L-14）。
 *
 * - `GET /courses/{courseId}/sales/stats`：已支付订单数 / 已支付金额（分）/ 退款订单数；
 * - 学习概览入口：弹窗复用 `GET /courses/{courseId}/learning/overview`；
 * - 学习进度入口：跳转 `/admin/courses/:courseId/students`（学生学习进度列表）。
 * 权限：教师本人课程 / OPERATOR / ADMIN；接口失败展示可重试空态，不阻塞课程编辑主流程。
 */

const props = defineProps<{ courseId: number; courseTitle?: string }>()

const router = useRouter()

const stats = ref<CourseSalesStats | null>(null)
const loading = ref(false)
const errorText = ref('')
const traceId = ref('')
const overviewVisible = ref(false)

const soldAmount = computed(() => (stats.value ? formatPrice(stats.value.paidAmountCent) : '—'))

async function load(): Promise<void> {
  const id = props.courseId
  if (!id || id <= 0) {
    return
  }
  loading.value = true
  errorText.value = ''
  traceId.value = ''
  try {
    stats.value = await fetchCourseSalesStats(id)
  } catch (error) {
    stats.value = null
    errorText.value = error instanceof ApiError ? error.message : '销售统计加载失败'
    traceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    loading.value = false
  }
}

function goStudents(): void {
  void router.push({ name: 'admin-course-students', params: { courseId: props.courseId } })
}

watch(
  () => props.courseId,
  () => void load(),
  { immediate: true }
)
</script>

<template>
  <section class="surface sales-card" data-test="sales-card">
    <header class="card-header">
      <div>
        <h2 class="panel-title">销售与学习</h2>
        <p class="panel-subtitle muted">
          销量/销售额为订单统计口径（当前 PAID 订单，退款按 REFUNDED 计）；学习人数与完成率见「学习概览」。
        </p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button :icon="User" data-test="sales-students-entry" @click="goStudents">
          学生学习进度
        </el-button>
        <el-button type="primary" plain data-test="sales-overview-button" @click="overviewVisible = true">
          学习概览
        </el-button>
      </div>
    </header>

    <div v-if="loading" class="card-state">
      <el-skeleton animated :rows="2" />
    </div>

    <el-result
      v-else-if="errorText"
      class="card-state"
      icon="warning"
      title="销售统计加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="traceId" class="trace-hint">traceId：<code>{{ traceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <div v-else-if="stats" class="stat-grid" data-test="sales-stats">
      <div class="stat-card">
        <span class="stat-label">已支付订单</span>
        <strong class="stat-value">{{ stats.paidOrderCount }}</strong>
      </div>
      <div class="stat-card">
        <span class="stat-label">销售额</span>
        <strong class="stat-value price">{{ soldAmount }}</strong>
        <span class="stat-hint muted">paidAmountCent = {{ stats.paidAmountCent }}</span>
      </div>
      <div class="stat-card">
        <span class="stat-label">退款订单</span>
        <strong class="stat-value">{{ stats.refundedOrderCount }}</strong>
      </div>
      <div class="stat-action">
        <span class="stat-label">学习概览入口</span>
        <p class="muted stat-hint">查看学习人数、完成率与平均进度，或进入学生学习进度列表。</p>
        <el-button type="primary" plain @click="goStudents">查看学生学习进度</el-button>
      </div>
    </div>

    <CourseLearningOverviewDialog
      v-model="overviewVisible"
      :course-id="courseId"
      :course-title="courseTitle"
    />
  </section>
</template>

<style scoped>
.sales-card {
  padding: 22px 24px;
}

.card-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.panel-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.panel-subtitle {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.7;
}

.header-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.card-state {
  padding: 8px 0;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr)) minmax(220px, 1.2fr);
  gap: 12px;
}

.stat-card,
.stat-action {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 14px 16px;
  border: 1px solid var(--cl-border);
  border-radius: 12px;
  background: #fbfdff;
}

.stat-action {
  background: linear-gradient(135deg, #eff6ff, #f5f3ff);
}

.stat-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.stat-value {
  color: var(--cl-ink);
  font-size: 24px;
  font-variant-numeric: tabular-nums;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.stat-value.price {
  color: #dc2626;
}

.stat-hint {
  font-size: 11px;
  line-height: 1.6;
}

@media (max-width: 960px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .stat-grid {
    grid-template-columns: 1fr;
  }
}
</style>
