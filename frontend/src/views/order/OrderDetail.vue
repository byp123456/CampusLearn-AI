<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, CreditCard, RefreshLeft } from '@element-plus/icons-vue'

import { ApiError, toUserMessage } from '@/api/errors'
import { enrollCourse } from '@/api/learning'
import { cancelOrder, fetchOrderDetail } from '@/api/order'
import type { OrderDetail } from '@/api/types'
import { orderStatusMeta, paymentStatusLabel } from '@/config/orderOptions'
import { confirmAction } from '@/utils/confirm'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifySuccess } from '@/utils/feedback'
import { formatPrice } from '@/utils/money'
import { canCancelOrder, canMockPayOrder, orderCourseTitle, timelineTitle } from './orderStatus'

/**
 * F7 订单详情（`/orders/:id`）：状态/金额/支付信息/状态机时间线 + 取消（二次确认）。
 * 模拟支付按钮仅在 `VITE_APP_ENV=local` 且订单为 PENDING_PAYMENT 时出现（D-FE-04）。
 */

const route = useRoute()
const router = useRouter()

const detail = ref<OrderDetail | null>(null)
const loading = ref(true)
const errorTitle = ref('')
const errorText = ref('')
const errorTraceId = ref('')
const busy = ref(false)

type MockPayHandler = (orderId: number) => Promise<OrderDetail>

/**
 * 模拟支付仅 local 环境可用（D-FE-04）。
 *
 * 该三元条件在构建期由 `import.meta.env.VITE_APP_ENV` 常量折叠：生产构建得到 `null`，
 * 动态导入分支被 Rollup 丢弃 —— 生产产物不包含 `/mock-pay` 请求入口（AC-FE-07）。
 */
const localMockPay: MockPayHandler | null =
  import.meta.env.VITE_APP_ENV === 'local'
    ? async (orderId) => (await import('@/api/mockPay')).mockPayOrder(orderId)
    : null
const mockPayEnabled = localMockPay !== null

const orderId = computed(() => {
  const raw = Array.isArray(route.params.id) ? route.params.id[0] : route.params.id
  return Number(raw)
})

const statusMeta = computed(() => orderStatusMeta(detail.value?.status))
const courseTitle = computed(() => (detail.value ? orderCourseTitle(detail.value) : '—'))
const showMockPay = computed(() => canMockPayOrder(detail.value?.status, mockPayEnabled))
const showCancel = computed(() => canCancelOrder(detail.value?.status))
const timeline = computed(() => detail.value?.timeline ?? [])
const justCreated = computed(() => route.query.created === '1')

function timelineType(status: string): 'success' | 'warning' | 'info' | 'danger' {
  switch (status) {
    case 'PAID':
    case 'REFUNDED':
      return 'success'
    case 'PENDING_PAYMENT':
    case 'REFUNDING':
      return 'warning'
    case 'CANCELLED':
    case 'EXPIRED':
      return 'info'
    default:
      return 'info'
  }
}

async function load(): Promise<void> {
  const id = orderId.value
  if (!Number.isInteger(id) || id <= 0) {
    loading.value = false
    detail.value = null
    errorTitle.value = '订单不存在'
    errorText.value = '订单链接无效，请返回订单列表重新选择。'
    return
  }

  loading.value = true
  errorTitle.value = ''
  errorText.value = ''
  errorTraceId.value = ''
  try {
    detail.value = await fetchOrderDetail(id)
  } catch (rawError) {
    detail.value = null
    const apiError = rawError instanceof ApiError ? rawError : null
    if (apiError?.code === 2002) {
      errorTitle.value = '无权查看该订单'
      errorText.value = '该订单不属于当前账号（2002），如需处理请联系管理员。'
    } else if (apiError?.code === 3001) {
      errorTitle.value = '订单不存在'
      errorText.value = '订单可能已被删除，或链接有误。'
    } else {
      errorTitle.value = '订单加载失败'
      errorText.value = toUserMessage(rawError)
    }
    errorTraceId.value = apiError?.traceId ?? ''
  } finally {
    loading.value = false
  }
}

async function handleCancel(): Promise<void> {
  if (!detail.value) {
    return
  }
  const outcome = await confirmAction({
    title: '取消订单',
    message: `确认取消订单「${detail.value.orderNo}」？取消后不可恢复，如需学习需重新下单。`,
    confirmText: '确认取消',
    requireReason: true,
    reasonRequired: false,
    reasonPlaceholder: '取消原因（选填，≤200 字）',
    danger: true
  })
  if (!outcome.confirmed) {
    return
  }
  busy.value = true
  try {
    detail.value = await cancelOrder(detail.value.orderId, outcome.reason || undefined)
    notifySuccess('订单已取消')
  } catch (error) {
    notifyError(error)
    // 4002（状态机非法）：刷新以展示服务端最新状态
    if (error instanceof ApiError && error.code === 4002) {
      await load()
    }
  } finally {
    busy.value = false
  }
}

async function handleMockPay(): Promise<void> {
  if (!detail.value || !localMockPay) {
    return
  }
  const outcome = await confirmAction({
    title: '模拟支付',
    message: `确认对订单「${detail.value.orderNo}」执行本地模拟支付 ${formatPrice(detail.value.amountCent)}？该入口仅在 local 环境可用。`,
    confirmText: '确认支付'
  })
  if (!outcome.confirmed) {
    return
  }
  busy.value = true
  try {
    detail.value = await localMockPay(detail.value.orderId)
    notifySuccess('模拟支付成功，订单状态已更新')
  } catch (error) {
    if (error instanceof ApiError && error.code === 3001) {
      notifyError(new Error('模拟支付未启用：请以 local profile 启动后端（默认已启用，重启后端即可）'))
    } else {
      notifyError(error)
    }
  } finally {
    busy.value = false
  }
}

function goOrders(): void {
  void router.push({ name: 'orders' })
}

function goCourse(): void {
  if (detail.value) {
    void router.push({ name: 'course-detail', params: { id: detail.value.courseId } })
  }
}

/**
 * 支付成功后「去学习」：调用 enroll（幂等）后跳转学习详情。
 * 支付成功时后端已通过订单事件自动开通，本入口同时兜底补偿历史已支付订单。
 */
async function goLearn(): Promise<void> {
  if (!detail.value) {
    return
  }
  busy.value = true
  try {
    await enrollCourse(detail.value.courseId)
    await router.push({ name: 'learning-detail', params: { courseId: detail.value.courseId } })
  } catch (error) {
    notifyError(error)
  } finally {
    busy.value = false
  }
}

watch(orderId, () => void load(), { immediate: true })
</script>

<template>
  <div class="page order-detail-page">
    <el-breadcrumb separator="/" class="crumbs">
      <el-breadcrumb-item :to="{ name: 'orders' }">我的订单</el-breadcrumb-item>
      <el-breadcrumb-item>{{ detail?.orderNo || '订单详情' }}</el-breadcrumb-item>
    </el-breadcrumb>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="10" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="warning"
      :title="errorTitle"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <div class="error-actions">
          <el-button @click="goOrders">返回订单列表</el-button>
          <el-button type="primary" @click="load">重新加载</el-button>
        </div>
      </template>
    </el-result>

    <template v-else-if="detail">
      <section class="surface hero">
        <div class="hero-main">
          <p class="hero-eyebrow">ORDER {{ detail.orderNo }}</p>
          <h1 class="hero-title">{{ courseTitle }}</h1>
          <p class="hero-sub muted">
            下单时间 {{ formatDateTime(detail.createdAt) }}
            <span v-if="detail.expireAt">· 有效期至 {{ formatDateTime(detail.expireAt) }}</span>
          </p>
        </div>
        <div class="hero-side">
          <el-tag :type="statusMeta.tagType" effect="dark" size="large">{{ statusMeta.label }}</el-tag>
          <p class="hero-amount">{{ formatPrice(detail.amountCent) }}</p>
        </div>
      </section>

      <el-alert
        v-if="justCreated && detail.status === 'PENDING_PAYMENT'"
        type="success"
        :closable="false"
        show-icon
        title="订单已创建，请在有效期内完成支付"
        :description="mockPayEnabled ? '当前为 local 环境，可直接使用下方「模拟支付」完成支付。' : '支付入口将在接入真实支付渠道后开放。'"
      />
      <el-alert
        v-if="!showCancel && detail.status === 'PAID'"
        type="success"
        :closable="false"
        show-icon
        title="支付成功，可开始学习"
      />

      <div class="detail-grid">
        <section class="surface panel">
          <h2 class="panel-title">订单信息</h2>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="订单号">{{ detail.orderNo }}</el-descriptions-item>
            <el-descriptions-item label="订单状态">{{ statusMeta.label }}</el-descriptions-item>
            <el-descriptions-item label="课程">
              <el-button link type="primary" @click="goCourse">{{ courseTitle }}</el-button>
            </el-descriptions-item>
            <el-descriptions-item label="订单金额">
              <span class="price">{{ formatPrice(detail.amountCent) }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ formatDateTime(detail.createdAt) }}</el-descriptions-item>
            <el-descriptions-item label="有效期至">{{ formatDateTime(detail.expireAt) }}</el-descriptions-item>
            <el-descriptions-item label="支付时间">{{ formatDateTime(detail.paidAt) }}</el-descriptions-item>
            <el-descriptions-item label="取消时间">{{ formatDateTime(detail.cancelledAt) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.cancelReason" label="取消原因" :span="2">
              {{ detail.cancelReason }}
            </el-descriptions-item>
          </el-descriptions>

          <p class="hint muted">{{ statusMeta.hint }}</p>
        </section>

        <section class="surface panel">
          <h2 class="panel-title">支付信息</h2>
          <el-descriptions v-if="detail.payment" :column="1" border size="small">
            <el-descriptions-item label="支付单号">{{ detail.payment.paymentNo }}</el-descriptions-item>
            <el-descriptions-item label="支付金额">
              {{ formatPrice(detail.payment.amountCent) }}
            </el-descriptions-item>
            <el-descriptions-item label="支付状态">{{ paymentStatusLabel(detail.payment.status) }}</el-descriptions-item>
            <el-descriptions-item label="支付时间">{{ formatDateTime(detail.payment.paidAt) }}</el-descriptions-item>
          </el-descriptions>
          <el-empty v-else description="暂无支付记录" :image-size="64" />

          <div class="action-row">
            <el-button
              v-if="detail.status === 'PAID'"
              type="success"
              :loading="busy"
              @click="goLearn"
            >
              去学习
            </el-button>
            <el-button
              v-if="showMockPay"
              type="success"
              :icon="CreditCard"
              :loading="busy"
              @click="handleMockPay"
            >
              模拟支付（local）
            </el-button>
            <el-button v-if="showCancel" type="danger" plain :loading="busy" @click="handleCancel">
              取消订单
            </el-button>
            <el-button :icon="RefreshLeft" @click="load">刷新状态</el-button>
            <el-button text :icon="ArrowLeft" @click="goOrders">返回订单列表</el-button>
          </div>
        </section>
      </div>

      <section class="surface panel">
        <h2 class="panel-title">状态时间线</h2>
        <el-timeline v-if="timeline.length > 0" class="timeline">
          <el-timeline-item
            v-for="(item, index) in timeline"
            :key="`${item.createdAt}-${index}`"
            :type="timelineType(item.toStatus)"
            :timestamp="formatDateTime(item.createdAt)"
            placement="top"
          >
            <p class="timeline-title">{{ timelineTitle(item) }}</p>
            <p v-if="item.reason" class="timeline-reason muted">{{ item.reason }}</p>
            <p v-if="item.operatorId" class="timeline-operator muted">操作人 ID：{{ item.operatorId }}</p>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else description="暂无状态变更记录" :image-size="64" />
      </section>
    </template>
  </div>
</template>

<style scoped>
.order-detail-page {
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

.hero {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 22px 24px;
}

.hero-eyebrow {
  color: var(--cl-primary);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  letter-spacing: 0.08em;
}

.hero-title {
  margin-top: 4px;
  color: var(--cl-ink);
  font-size: 22px;
  font-weight: 750;
  letter-spacing: -0.01em;
}

.hero-sub {
  margin-top: 6px;
  font-size: 12px;
}

.hero-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
}

.hero-amount {
  color: #dc2626;
  font-size: 28px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
}

.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(0, 1fr);
  gap: 16px;
}

.panel {
  padding: 20px 22px;
}

.panel-title {
  margin-bottom: 14px;
  color: var(--cl-ink);
  font-size: 16px;
  font-weight: 700;
}

.hint {
  margin-top: 10px;
  font-size: 12px;
}

.action-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
}

.timeline {
  padding-left: 4px;
}

.timeline-title {
  color: var(--cl-ink);
  font-size: 14px;
  font-weight: 600;
}

.timeline-reason,
.timeline-operator {
  margin-top: 2px;
  font-size: 12px;
}

.trace-hint code {
  padding: 2px 6px;
  border-radius: 6px;
  background: #f1f5f9;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.error-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
  margin-top: 8px;
}

@media (max-width: 960px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}
</style>


