<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh, Search } from '@element-plus/icons-vue'

import { fetchAdminOrders, refundOrder } from '@/api/admin'
import { ApiError, toUserMessage } from '@/api/errors'
import type { OrderStatus, OrderSummary, PageResult } from '@/api/types'
import { ORDER_STATUS_OPTIONS, orderStatusMeta } from '@/config/orderOptions'
import { formatDateTime } from '@/utils/datetime'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import { centToYuanPlain, formatPrice } from '@/utils/money'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import { positiveIntOrUndefined } from '../adminQuery'
import { buildRefundRequest, refundAmountIssue, refundReasonIssue } from '../adminRules'
import { canRefundOrder } from '@/views/order/orderStatus'

/**
 * F9 管理端订单查询（`/admin/orders`，ADMIN）：用户/课程/状态筛选 + 退款二次确认。
 *
 * 退款：`POST /admin/orders/{orderId}/refund`，`amountCent` ≤ 原额、`confirm=true`，
 * 状态机 PAID → REFUNDING → REFUNDED（后端同事务完成并落审计）。
 */

const router = useRouter()

const filters = reactive<{ userId: string; courseId: string; status: OrderStatus | '' }>({
  userId: '',
  courseId: '',
  status: ''
})
const result = ref<PageResult<OrderSummary> | null>(null)
const page = ref(1)
const pageSize = ref(10)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')

const refundVisible = ref(false)
const refundTarget = ref<OrderSummary | null>(null)
const refundAmountYuan = ref('')
const refundReason = ref('')
const refundSubmitting = ref(false)

const orders = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && orders.value.length === 0)
const maxPage = computed(() => maxPageFor(pageSize.value))

async function load(): Promise<void> {
  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    result.value = await fetchAdminOrders({
      userId: positiveIntOrUndefined(filters.userId),
      courseId: positiveIntOrUndefined(filters.courseId),
      status: filters.status || undefined,
      page: page.value,
      pageSize: pageSize.value
    })
  } catch (error) {
    result.value = null
    errorText.value = toUserMessage(error)
    errorTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    loading.value = false
  }
}

function applyFilters(): void {
  page.value = 1
  void load()
}

function resetFilters(): void {
  filters.userId = ''
  filters.courseId = ''
  filters.status = ''
  page.value = 1
  void load()
}

function handlePageChange(next: number): void {
  if (next > maxPage.value) {
    notifyWarning(`按每页 ${pageSize.value} 条计算，最多可查看第 ${maxPage.value} 页`)
    return
  }
  page.value = next
  void load()
}

function handleSizeChange(size: number): void {
  pageSize.value = size
  page.value = 1
  void load()
}

function openRefund(order: OrderSummary): void {
  refundTarget.value = order
  refundAmountYuan.value = centToYuanPlain(order.amountCent)
  refundReason.value = ''
  refundVisible.value = true
}

async function submitRefund(): Promise<void> {
  const order = refundTarget.value
  if (!order) {
    return
  }
  const amountIssue = refundAmountIssue(refundAmountYuan.value, order.amountCent)
  if (amountIssue) {
    notifyWarning(amountIssue)
    return
  }
  const reasonIssue = refundReasonIssue(refundReason.value)
  if (reasonIssue) {
    notifyWarning(reasonIssue)
    return
  }
  const payload = buildRefundRequest(refundAmountYuan.value, refundReason.value, order.amountCent)
  if (!payload) {
    notifyWarning('退款参数不合法，请检查金额与原因')
    return
  }

  refundSubmitting.value = true
  try {
    const detail = await refundOrder(order.orderId, payload)
    notifySuccess(`订单 ${detail.orderNo} 已退款（${formatPrice(payload.amountCent)}）`)
    refundVisible.value = false
    await load()
  } catch (error) {
    notifyError(error)
  } finally {
    refundSubmitting.value = false
  }
}

function openDetail(order: OrderSummary): void {
  void router.push({ name: 'order-detail', params: { id: order.orderId } })
}

onMounted(() => void load())
</script>

<template>
  <div class="page admin-order-list">
    <div class="page-header">
      <div>
        <h1 class="page-title">订单管理</h1>
        <p class="page-subtitle">
          共 <strong class="text-strong">{{ loading ? '—' : total }}</strong> 笔订单 · 退款需二次确认并写入审计
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-form class="filter-panel surface" :model="filters" inline @submit.prevent="applyFilters">
      <el-form-item label="用户 ID">
        <el-input v-model="filters.userId" placeholder="如 10001" maxlength="12" clearable class="input-id" />
      </el-form-item>
      <el-form-item label="课程 ID">
        <el-input v-model="filters.courseId" placeholder="如 20001" maxlength="12" clearable class="input-id" />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" placeholder="全部状态" clearable class="select">
          <el-option v-for="item in ORDER_STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="muted filter-note">
        接口：<code>GET /api/v1/admin/orders</code>（契约中的 from/to 后端未实现，本页不提供）
      </span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="订单列表加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="empty" class="state-panel surface" description="没有符合条件的订单" />

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="orders" stripe class="order-table">
          <el-table-column label="订单" min-width="200">
            <template #default="{ row }">
              <div class="order-cell">
                <span class="order-no">{{ row.orderNo }}</span>
                <span class="muted order-sub">订单 ID {{ row.orderId }} · 课程 ID {{ row.courseId }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="课程" min-width="180">
            <template #default="{ row }">
              <span>{{ row.courseTitle || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="金额" width="120" align="right">
            <template #default="{ row }">
              <span class="price">{{ formatPrice(row.amountCent) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="orderStatusMeta(row.status).tagType" effect="plain" size="small">
                {{ orderStatusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="170">
            <template #default="{ row }">
              <span class="muted">{{ formatDateTime(row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center" fixed="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button link type="primary" @click="openDetail(row)">详情</el-button>
                <el-button v-if="canRefundOrder(row.status)" link type="danger" @click="openRefund(row)">
                  退款
                </el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="pagination-bar">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next"
          :total="total"
          :current-page="page"
          :page-size="pageSize"
          :page-sizes="[...PAGE_SIZE_OPTIONS]"
          :pager-count="7"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
        <span class="muted page-note">退款仅对「已支付」订单开放；退款金额不得超过订单金额。</span>
      </div>
    </template>

    <el-dialog v-model="refundVisible" title="订单退款" width="480px" :close-on-click-modal="false">
      <template v-if="refundTarget">
        <div class="refund-summary">
          <p><span class="muted">订单号</span><strong class="mono">{{ refundTarget.orderNo }}</strong></p>
          <p><span class="muted">课程</span><span>{{ refundTarget.courseTitle || '—' }}</span></p>
          <p><span class="muted">订单金额</span><span class="price">{{ formatPrice(refundTarget.amountCent) }}</span></p>
        </div>

        <el-form label-position="top" class="refund-form">
          <el-form-item label="退款金额（元）">
            <el-input v-model="refundAmountYuan" inputmode="decimal" placeholder="如 99.00">
              <template #append>元</template>
            </el-input>
          </el-form-item>
          <el-form-item label="退款原因">
            <el-input
              v-model="refundReason"
              type="textarea"
              :rows="3"
              maxlength="200"
              show-word-limit
              placeholder="选填，将写入审计日志（≤200 字）"
            />
          </el-form-item>
        </el-form>

        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="退款为高风险操作"
          description="确认后订单状态将变为 REFUNDED（PAID → REFUNDING → REFUNDED），并写入审计日志。"
        />
      </template>

      <template #footer>
        <el-button @click="refundVisible = false">取消</el-button>
        <el-button type="danger" :loading="refundSubmitting" @click="submitRefund">确认退款</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-order-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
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

.input-id {
  width: 120px;
}

.select {
  width: 150px;
}

.filter-note {
  font-size: 12px;
}

.filter-note code {
  padding: 1px 5px;
  border-radius: 5px;
  background: #f1f5f9;
}

.state-panel {
  padding: 24px;
}

.table-wrap {
  overflow: hidden;
  padding: 4px 6px;
}

.order-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.order-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.order-no {
  color: var(--cl-ink);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
}

.order-sub {
  font-size: 11px;
}

.row-actions {
  display: flex;
  justify-content: center;
  gap: 2px 8px;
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

.refund-summary {
  display: grid;
  gap: 6px;
  margin-bottom: 14px;
  padding: 12px 14px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: #f8fafc;
  font-size: 13px;
}

.refund-summary p {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.mono {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
}

.refund-form {
  margin-bottom: 4px;
}
</style>
