<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ShoppingCart } from '@element-plus/icons-vue'

import { fetchCourseDetail } from '@/api/course'
import { ApiError } from '@/api/errors'
import { createOrder } from '@/api/order'
import type { CourseDetail } from '@/api/types'
import { COURSE_STATUS_META, DIFFICULTY_LABELS } from '@/config/courseOptions'
import { isMockPayEnabled } from '@/config/env'
import { useAuthStore } from '@/stores/auth'
import { notifyInfo, notifySuccess, notifyWarning } from '@/utils/feedback'
import { IdempotencyKeyStore } from '@/utils/idempotency'
import { formatPrice } from '@/utils/money'
import {
  CHECKOUT_REMARK_MAX,
  checkoutBlockReason,
  describeCheckoutError,
  normalizeRemark,
  remarkIssue,
  type CheckoutErrorInfo
} from './checkout'

/**
 * F6 确认下单（`/checkout/:courseId`）。
 *
 * - 进入页面生成 UUID v4 幂等键，失败重试复用，成功后重置（FE-mvp §5.3）；
 * - 金额只展示后端返回的「分」，分转元由工具函数完成；
 * - local 环境提示可在订单详情使用「模拟支付」（D-FE-04）。
 */

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const keyStore = new IdempotencyKeyStore()
const idempotencyKey = ref(keyStore.current())
const localMockPay = isMockPayEnabled()

const course = ref<CourseDetail | null>(null)
const loading = ref(true)
const loadError = ref('')
const loadTraceId = ref('')

const remark = ref('')
const submitting = ref(false)
const submitError = ref<CheckoutErrorInfo | null>(null)

const courseId = computed(() => {
  const raw = Array.isArray(route.params.courseId) ? route.params.courseId[0] : route.params.courseId
  return Number(raw)
})

const isOnShelf = computed(() => course.value?.status === 'ON_SHELF')
const statusMeta = computed(() => COURSE_STATUS_META[course.value?.status ?? 'DRAFT'] ?? COURSE_STATUS_META.DRAFT)
const difficultyLabel = computed(() => {
  const difficulty = course.value?.difficulty
  return difficulty ? (DIFFICULTY_LABELS[difficulty] ?? difficulty) : '—'
})
const teacherName = computed(
  () => course.value?.teacher?.nickname || course.value?.teacherName || '讲师待定'
)
const canSubmit = computed(() => !submitting.value && !loading.value && isOnShelf.value)

async function load(): Promise<void> {
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    loading.value = false
    course.value = null
    loadError.value = '课程链接无效，请返回课程中心重新选择。'
    return
  }

  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    course.value = await fetchCourseDetail(id)
  } catch (rawError) {
    course.value = null
    const apiError = rawError instanceof ApiError ? rawError : null
    if (apiError?.code === 3001) {
      loadError.value = '课程不存在，可能已被删除。'
    } else if (apiError?.code === 3002) {
      loadError.value = '课程未上架，暂不可下单。'
    } else {
      loadError.value = apiError?.message ?? '课程加载失败，请稍后重试。'
    }
    loadTraceId.value = apiError?.traceId ?? ''
  } finally {
    loading.value = false
  }
}

function redirectToLogin(): void {
  void router.push({ name: 'login', query: { redirect: route.fullPath } })
}

async function submit(): Promise<void> {
  const block = checkoutBlockReason({
    isAuthenticated: auth.isAuthenticated,
    onShelf: isOnShelf.value,
    loading: loading.value
  })
  if (block) {
    notifyWarning(block)
    if (!auth.isAuthenticated) {
      redirectToLogin()
    }
    return
  }
  if (!course.value) {
    return
  }
  const issue = remarkIssue(remark.value)
  if (issue) {
    notifyWarning(issue)
    return
  }

  submitting.value = true
  submitError.value = null
  try {
    // 失败重试复用同一 Key；成功后立即重置（§1.6 / FE-mvp §5.3）。
    const outcome = await createOrder(
      { courseId: course.value.courseId, remark: normalizeRemark(remark.value) },
      keyStore.current()
    )
    keyStore.reset()
    idempotencyKey.value = keyStore.current()
    if (outcome.replayed) {
      notifyInfo('检测到重复提交，后端返回了首次下单结果（Idempotent-Replay）')
    } else {
      notifySuccess('下单成功，请在有效期内完成支付')
    }
    await router.replace({
      name: 'order-detail',
      params: { id: outcome.order.orderId },
      query: { created: '1' }
    })
  } catch (error) {
    const info = describeCheckoutError(error)
    if (info.resetKey) {
      // 4003：同 Key 不同请求体，必须换新 Key 才能重试。
      keyStore.reset()
      idempotencyKey.value = keyStore.current()
    }
    submitError.value = info
    notifyWarning(info.message)
    if (info.recovery === 'relogin') {
      redirectToLogin()
    }
  } finally {
    submitting.value = false
  }
}

function backToCourse(): void {
  if (course.value) {
    void router.push({ name: 'course-detail', params: { id: course.value.courseId } })
    return
  }
  void router.push({ name: 'courses' })
}

function goOrders(): void {
  void router.push({ name: 'orders' })
}

watch(courseId, () => void load(), { immediate: true })
</script>

<template>
  <div class="page checkout-page">
    <el-breadcrumb separator="/" class="crumbs">
      <el-breadcrumb-item :to="{ name: 'courses' }">课程中心</el-breadcrumb-item>
      <el-breadcrumb-item v-if="course" :to="{ name: 'course-detail', params: { id: course.courseId } }">
        {{ course.title }}
      </el-breadcrumb-item>
      <el-breadcrumb-item>确认下单</el-breadcrumb-item>
    </el-breadcrumb>

    <div v-if="loading" class="skeleton-panel surface">
      <el-skeleton animated :rows="8" />
    </div>

    <el-result
      v-else-if="loadError"
      class="state-panel surface"
      icon="warning"
      title="无法下单"
      :sub-title="loadError"
    >
      <template #extra>
        <p v-if="loadTraceId" class="trace-hint">traceId：<code>{{ loadTraceId }}</code></p>
        <el-button type="primary" @click="backToCourse">返回课程中心</el-button>
      </template>
    </el-result>

    <template v-else-if="course">
      <div class="page-header">
        <div>
          <h1 class="page-title">确认订单</h1>
          <p class="page-subtitle">
            金额与课程信息由服务端返回（单位：分）；提交后生成待支付订单，可在订单详情完成模拟支付。
          </p>
        </div>
        <el-tag :type="statusMeta.tagType" effect="plain">{{ statusMeta.label }}</el-tag>
      </div>

      <div class="checkout-layout">
        <div class="checkout-main">
          <section class="surface panel">
            <h2 class="panel-title">课程快照</h2>
            <div class="course-row">
              <div class="course-cover">
                <img v-if="course.coverUrl" :src="course.coverUrl" :alt="course.title" />
                <span v-else aria-hidden="true">{{ course.title.slice(0, 1).toUpperCase() }}</span>
              </div>
              <div class="course-info">
                <p class="course-title">{{ course.title }}</p>
                <p class="muted">
                  {{ teacherName }} · {{ course.category }}
                  <span v-if="course.major">· {{ course.major }}</span>
                </p>
                <div class="course-tags">
                  <el-tag size="small" effect="plain" type="info">{{ difficultyLabel }}</el-tag>
                  <el-tag v-if="course.studentCount > 0" size="small" effect="plain">
                    {{ course.studentCount }} 人在学
                  </el-tag>
                </div>
                <p v-if="course.description" class="course-desc">{{ course.description }}</p>
              </div>
            </div>
          </section>

          <section class="surface panel">
            <h2 class="panel-title">订单备注</h2>
            <el-input
              v-model="remark"
              type="textarea"
              :rows="3"
              :maxlength="CHECKOUT_REMARK_MAX"
              show-word-limit
              placeholder="选填：告知讲师你的学习目标或时间安排（不超过 200 字）"
            />
            <p class="muted note">备注仅随订单保存，不参与金额计算。</p>
          </section>

          <section class="surface panel">
            <h2 class="panel-title">幂等与重试</h2>
            <p class="key-line">
              本次幂等键：<code data-test="idempotency-key">{{ idempotencyKey }}</code>
            </p>
            <p class="muted note">
              进入页面时生成 UUID v4；提交失败重试复用同一 Key，成功后自动换新（契约 §1.6）。
              若服务端返回 4003（同 Key 不同请求体），页面会自动重置 Key。
            </p>
          </section>
        </div>

        <aside class="checkout-aside">
          <section class="surface summary">
            <p class="summary-label">应付金额</p>
            <p class="summary-price">{{ formatPrice(course.priceCent) }}</p>

            <dl class="summary-rows">
              <div>
                <dt>课程价格</dt>
                <dd>{{ formatPrice(course.priceCent) }}</dd>
              </div>
              <div>
                <dt>优惠</dt>
                <dd>—</dd>
              </div>
              <div class="summary-total">
                <dt>订单金额</dt>
                <dd>{{ formatPrice(course.priceCent) }}</dd>
              </div>
            </dl>

            <el-alert
              v-if="!isOnShelf"
              class="shelf-alert"
              type="warning"
              :closable="false"
              show-icon
              title="课程当前不可购买（未上架）"
            />

            <el-button
              class="submit-btn"
              type="primary"
              size="large"
              :icon="ShoppingCart"
              :loading="submitting"
              :disabled="!canSubmit"
              @click="submit"
            >
              {{ submitting ? '提交中…' : '提交订单' }}
            </el-button>

            <p v-if="!auth.isAuthenticated" class="muted note">
              需要登录后才能下单，点击提交会跳转登录页。
            </p>
            <p v-else-if="localMockPay" class="local-hint">
              local 环境：下单后可在订单详情点击「模拟支付」完成支付。
            </p>

            <el-button text class="back-link" :icon="ArrowLeft" @click="backToCourse">返回课程详情</el-button>
          </section>

          <section v-if="submitError" class="surface error-panel">
            <p class="error-title">{{ submitError.message }}</p>
            <p v-if="submitError.detail" class="muted note">服务端：{{ submitError.detail }}</p>
            <p v-if="submitError.traceId" class="trace-hint">
              traceId：<code>{{ submitError.traceId }}</code>
            </p>
            <div class="error-actions">
              <el-button v-if="submitError.recovery === 'view-orders'" type="primary" size="small" @click="goOrders">
                查看我的订单
              </el-button>
              <el-button v-if="submitError.recovery === 'relogin'" type="primary" size="small" @click="redirectToLogin">
                重新登录
              </el-button>
              <el-button v-if="submitError.recovery === 'refresh'" size="small" @click="load">刷新课程</el-button>
              <el-button size="small" @click="submitError = null">关闭</el-button>
            </div>
          </section>
        </aside>
      </div>
    </template>
  </div>
</template>

<style scoped>
.checkout-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.crumbs {
  padding: 0 2px;
}

.skeleton-panel,
.state-panel {
  padding: 24px;
}

.checkout-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 18px;
  align-items: start;
}

.checkout-main {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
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

.course-row {
  display: grid;
  grid-template-columns: 96px minmax(0, 1fr);
  gap: 16px;
}

.course-cover {
  display: grid;
  height: 96px;
  place-items: center;
  overflow: hidden;
  border-radius: 12px;
  background: linear-gradient(135deg, #dbeafe, #ede9fe);
  color: var(--cl-primary);
  font-size: 34px;
  font-weight: 800;
}

.course-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.course-info {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.course-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.course-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.course-desc {
  display: -webkit-box;
  overflow: hidden;
  color: var(--cl-muted);
  font-size: 13px;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.note {
  margin-top: 8px;
  font-size: 12px;
}

.key-line {
  color: var(--cl-text);
  font-size: 13px;
  word-break: break-all;
}

.key-line code {
  padding: 2px 6px;
  border-radius: 6px;
  background: #f1f5f9;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.checkout-aside {
  position: sticky;
  top: 90px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.summary {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 22px;
}

.summary-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.summary-price {
  color: #dc2626;
  font-size: 34px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  line-height: 1.1;
}

.summary-rows {
  display: grid;
  gap: 8px;
  margin: 4px 0;
  padding: 12px 0;
  border-top: 1px dashed var(--cl-border);
  border-bottom: 1px dashed var(--cl-border);
  font-size: 13px;
}

.summary-rows > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.summary-rows dt {
  color: var(--cl-muted);
}

.summary-rows dd {
  color: var(--cl-text);
  font-variant-numeric: tabular-nums;
}

.summary-total dd {
  color: var(--cl-ink);
  font-size: 15px;
  font-weight: 700;
}

.shelf-alert {
  margin-top: 2px;
}

.submit-btn {
  width: 100%;
  margin-top: 4px;
}

.local-hint {
  padding: 8px 10px;
  border-radius: 8px;
  background: #eff6ff;
  color: var(--cl-primary-dark);
  font-size: 12px;
}

.back-link {
  align-self: flex-start;
}

.error-panel {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px 18px;
  border-color: #fecaca;
  background: #fff7f7;
}

.error-title {
  color: #b91c1c;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.6;
}

.error-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 4px;
}

@media (max-width: 1000px) {
  .checkout-layout {
    grid-template-columns: 1fr;
  }

  .checkout-aside {
    position: static;
  }
}
</style>
