<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()
</script>

<template>
  <div class="error-page">
    <div class="error-card surface">
      <p class="error-code">403</p>
      <h1>没有访问该页面的权限</h1>
      <p class="error-desc">
        当前账号角色不足以访问此页面。前端路由守卫仅做体验层拦截，最终权限以服务端 403 判定为准。
      </p>
      <div class="error-actions">
        <el-button @click="router.back()">返回上一页</el-button>
        <el-button type="primary" @click="router.push({ name: 'courses' })">回到课程中心</el-button>
      </div>
    </div>
  </div>
</template>
