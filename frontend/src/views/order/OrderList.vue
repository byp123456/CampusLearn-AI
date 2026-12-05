<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Refresh, Search, Tickets } from '@element-plus/icons-vue'

import { ApiError, toUserMessage } from '@/api/errors'
import { fetchOrders } from '@/api/order'
import type { OrderSummary, PageResult } from '@/api/types'
import { ORDER_STATUS_OPTIONS, orderStatusMeta } from '@/config/orderOptions'
import { formatDateTime } from '@/utils/datetime'
import { notifyWarning } from '@/utils/feedback'
import { formatPrice } from '@/utils/money'
import { maxPageFor, PAGE_SIZE_OPTIONS } from '@/utils/pagination'
import {
  buildOrderApiParams,
  buildOrderQuery,
  createDefaultOrderQuery,
  parseOrderQuery,
  type OrderListQueryState
} from './orderQuery'

/**
 * F7 我的订单（`/orders`）：状态筛选 + 分页 + 空态，筛选条件同步 URL（FE-mvp §5.5）。
 */

const route = useRoute()
const router = useRouter()

const state = reactive<OrderListQueryState>(createDefaultOrderQuery())
const result = ref<PageResult<OrderSummary> | null>(null)
const loading = ref(false)
const errorText = ref('')
const errorTraceId = ref('')

let requestSeq = 0

const orders = computed(() => result.value?.records ?? [])
const total = computed(() => result.value?.total ?? 0)
const empty = computed(() => !loading.value && !errorText.value && orders.value.length === 0)
const maxPage = computed(() => maxPageFor(state.pageSize))
const activeStatusLabel = computed(() =>
  state.status ? orderStatusMeta(state.status).label : '全部状态'
)

async function load(): Promise<void> {
  const seq = ++requestSeq
  loading.value = true
  errorText.value = ''
  errorTraceId.value = ''
  try {
    const page = await fetchOrders(buildOrderApiParams(state))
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

function navigate(next: OrderListQueryState): void {
  const target = buildOrderQuery(next)
  const current = buildOrderQuery(parseOrderQuery(route.query))
  if (JSON.stringify(target) === JSON.stringify(current)) {
    void load()
    return
  }
  void router.push({ name: 'orders', query: target })
}

function applyFilters(): void {
  state.page = 1
  navigate(state)
}

function resetFilters(): void {
  Object.assign(state, createDefaultOrderQuery())
  navigate(state)
}

function handlePageChange(page: number): void {
  if (page === state.page) {
    return
  }
  if (page > maxPage.value) {
    notifyWarning(`按每页 ${state.pageSize} 条计算，最多可查看第 ${maxPage.value} 页`)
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

function openOrder(order: OrderSummary): void {
  void router.push({ name: 'order-detail', params: { id: order.orderId } })
}

watch(
  () => route.query,
  (query) => {
    Object.assign(state, parseOrderQuery(query))
    void load()
  },
  { immediate: true }
)
</script>

<template>
  <div class="page order-list">
    <div class="page-header">
      <div>
        <h1 class="page-title">我的订单</h1>
        <p class="page-subtitle">
          共 <strong class="text-strong">{{ loading ? '—' : total }}</strong> 笔订单 · 当前筛选：{{ activeStatusLabel }}
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-form class="filter-panel surface" :model="state" inline @submit.prevent="applyFilters">
      <el-form-item label="订单状态">
        <el-select v-model="state.status" placeholder="全部状态" clearable class="status-select">
          <el-option v-for="item in ORDER_STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" native-type="submit">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </el-form-item>
      <span class="filter-note muted">按订单状态筛选，刷新后会保留当前条件。</span>
    </el-form>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="6" />
    </div>

    <el-result
      v-else-if="errorText"
      class="state-panel surface"
      icon="error"
      title="订单加载失败"
      :sub-title="errorText"
    >
      <template #extra>
        <p v-if="errorTraceId" class="trace-hint">traceId：<code>{{ errorTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="empty" class="state-panel surface" description="还没有订单">
      <p class="muted">去课程中心挑一门课，下单后可在这里查看支付与状态。</p>
      <el-button type="primary" :icon="Tickets" @click="router.push({ name: 'courses' })">去逛课程</el-button>
    </el-empty>

    <template v-else>
      <div class="surface table-wrap">
        <el-table :data="orders" stripe class="order-table" @row-click="openOrder">
          <el-table-column prop="orderNo" label="订单号" min-width="180">
            <template #default="{ row }">
              <span class="order-no">{{ row.orderNo }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="courseTitle" label="课程" min-width="200">
            <template #default="{ row }">
              <span class="course-title">{{ row.courseTitle || '课程信息已失效' }}</span>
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
          <el-table-column label="操作" width="100" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openOrder(row)">查看</el-button>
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
        <span class="muted page-note">订单按创建时间分页展示。</span>
      </div>
    </template>
  </div>
</template>

<style scoped>
.order-list {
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

.status-select {
  width: 180px;
}

.filter-note {
  font-size: 12px;
}

.state-panel {
  padding: 24px;
}

.table-wrap {
  overflow-x: auto;
  padding: 4px 6px;
}

.order-table {
  min-width: 820px;
  cursor: pointer;
}

.order-table :deep(th.el-table__cell) {
  background: var(--cl-surface-subtle);
  color: var(--cl-muted);
  font-weight: 600;
}

.order-no {
  color: var(--cl-ink);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
}

.course-title {
  color: var(--cl-text);
  font-weight: 500;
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

@media (max-width: 640px) {
  .filter-panel {
    align-items: stretch;
    flex-direction: column;
  }

  .status-select {
    width: 100%;
  }

  .pagination-bar {
    align-items: flex-start;
    flex-direction: column;
  }

  .pagination-bar :deep(.el-pagination) {
    max-width: 100%;
    overflow-x: auto;
  }
}
</style>
