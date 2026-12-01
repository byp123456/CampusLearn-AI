<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ChatDotRound } from '@element-plus/icons-vue'

const route = useRoute()
const router = useRouter()

const title = computed(() => (typeof route.meta.title === 'string' ? route.meta.title : '该功能'))
</script>

<template>
  <div class="page">
    <div class="coming-soon surface">
      <el-tag type="warning" effect="plain" round>M2 阶段</el-tag>
      <h1>{{ title }}将在 M2 接入</h1>
      <p>
        学生端闭环（登录 → 浏览课程 → 下单 → 模拟支付 → 我的订单）与管理端（课程/用户/订单/审计）已在
        M1.5 前端 F1–F9 交付；AI 答疑需要 `ai-service` 的 RAG 能力，按计划在 M2 接入。
      </p>
      <ul class="coming-list">
        <li><strong>答疑</strong>：`POST /api/v1/ai/chat`（检索 → 引用 → 置信度判断）</li>
        <li><strong>引用来源</strong>：每条回答必须返回文档/分片引用（无引用视为不合格）</li>
        <li><strong>兜底</strong>：低置信度返回 FAQ，熔断降级到本地模型/FAQ</li>
      </ul>
      <p class="coming-note">
        本页不调用未实现的 AI 接口，避免出现「假回答」；M2 将替换为真实流式对话（SSE）。
      </p>
      <el-button type="primary" @click="router.push({ name: 'courses' })">返回课程中心</el-button>
      <el-button :icon="ChatDotRound" text @click="router.push({ name: 'orders' })">查看我的订单</el-button>
    </div>
  </div>
</template>

<style scoped>
.coming-soon {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 12px;
  padding: 36px;
  max-width: 760px;
  margin: 40px auto;
}

.coming-soon h1 {
  color: var(--cl-ink);
  font-size: 24px;
  font-weight: 750;
}

.coming-soon p {
  color: var(--cl-muted);
  font-size: 14px;
}

.coming-list {
  display: grid;
  gap: 6px;
  padding: 14px 16px;
  border-radius: 12px;
  background: #f8fafc;
  color: var(--cl-text);
  font-size: 13px;
  width: 100%;
}

.coming-list strong {
  color: var(--cl-ink);
}

.coming-note {
  font-size: 12px;
}
</style>
