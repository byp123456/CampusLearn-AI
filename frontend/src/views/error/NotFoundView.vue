<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()
</script>

<template>
  <div class="error-page">
    <div class="error-card surface">
      <p class="error-code">404</p>
      <h1>页面不存在</h1>
      <p class="error-desc">
        链接可能已失效或输入有误。你可以回到课程中心，继续浏览当前已上架的课程。
      </p>
      <div class="error-actions">
        <el-button @click="router.back()">返回上一页</el-button>
        <el-button type="primary" @click="router.push({ name: 'courses' })">回到课程中心</el-button>
      </div>
    </div>
  </div>
</template>
