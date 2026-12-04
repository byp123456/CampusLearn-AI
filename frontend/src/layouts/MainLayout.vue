<script setup lang="ts">
import { computed, ref, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ChatDotRound, ChatLineSquare, Collection, DataAnalysis, Document, List, MagicStick, Notebook, Reading, SwitchButton, Tickets, User } from '@element-plus/icons-vue'

import { ROLE_LABELS } from '@/config/courseOptions'
import { useAuthStore } from '@/stores/auth'
import { notifySuccess } from '@/utils/feedback'
import { activeMenuKey, menuItemsForRole } from './menu'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const MENU_ICONS: Readonly<Record<string, Component>> = {
  courses: Reading,
  learning: Collection,
  orders: Tickets,
  ai: ChatDotRound,
  'admin-courses': Notebook,
  'admin-users': User,
  'admin-orders': List,
  'admin-audit': Document,
  'admin-ai': MagicStick,
  'admin-ai-quality': DataAnalysis,
  'admin-ai-faq': ChatLineSquare
}

const menuItems = computed(() => menuItemsForRole(auth.role))
const activeMenu = computed(() => activeMenuKey(route.path))
const loggingOut = ref(false)

function iconFor(key: string): Component {
  return MENU_ICONS[key] ?? Reading
}

async function handleLogout(): Promise<void> {
  if (loggingOut.value) {
    return
  }
  loggingOut.value = true
  try {
    await auth.logout()
    notifySuccess('已退出登录')
    await router.replace({ name: 'login' })
  } finally {
    loggingOut.value = false
  }
}

function handleCommand(command: string | number | object): void {
  if (command === 'profile') {
    void router.push({ name: 'profile' })
    return
  }
  if (command === 'logout') {
    void handleLogout()
  }
}
</script>

<template>
  <div class="app-shell">
    <header class="app-header">
      <router-link class="brand" to="/courses" aria-label="CampusLearn AI 首页">
        <span class="brand-mark" aria-hidden="true">C</span>
        <span class="brand-text">
          <strong>CampusLearn AI</strong>
          <small>AI 增强校园学习平台</small>
        </span>
      </router-link>

      <nav class="header-nav" aria-label="主导航">
        <router-link class="header-link" :class="{ 'is-active': route.path.startsWith('/courses') }" to="/courses">
          课程中心
        </router-link>
        <router-link
          v-if="auth.isAuthenticated"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/learning') }"
          to="/learning"
        >
          我的学习
        </router-link>
        <router-link
          v-if="auth.isAuthenticated"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/ai') }"
          to="/ai"
        >
          AI 答疑
        </router-link>
        <router-link
          v-if="auth.hasAnyRole(['STUDENT', 'ADMIN'])"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/orders') }"
          to="/orders"
        >
          我的订单
        </router-link>
        <router-link
          v-if="auth.isAdminLike"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/admin') }"
          to="/admin/courses"
        >
          管理端
        </router-link>
      </nav>

      <div class="header-actions">
        <el-dropdown v-if="auth.isAuthenticated" trigger="click" @command="handleCommand">
          <button class="user-trigger" type="button">
            <el-avatar :size="30" class="user-avatar">{{ auth.displayName.slice(0, 1).toUpperCase() }}</el-avatar>
            <span class="user-meta">
              <strong>{{ auth.displayName }}</strong>
              <small>{{ ROLE_LABELS[auth.role] }}</small>
            </span>
            <el-icon class="user-caret"><ArrowDown /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile" :icon="User">个人资料</el-dropdown-item>
              <el-dropdown-item command="logout" :disabled="loggingOut" :icon="SwitchButton">
                退出登录
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>

        <template v-else>
          <el-button
            text
            @click="router.push({ name: 'login', query: { redirect: route.fullPath } })"
          >
            登录
          </el-button>
          <el-button type="primary" round @click="router.push({ name: 'register' })">免费注册</el-button>
        </template>
      </div>
    </header>

    <div class="app-body">
      <aside class="app-aside">
        <el-menu :default-active="activeMenu" class="side-menu" router>
          <template v-for="item in menuItems" :key="item.key">
            <el-sub-menu v-if="item.children && item.children.length > 0" :index="item.key">
              <template #title>
                <el-icon><component :is="iconFor(item.key)" /></el-icon>
                <span>{{ item.label }}</span>
              </template>
              <el-menu-item
                v-for="child in item.children"
                :key="child.key"
                :index="child.to ?? child.key"
                :disabled="child.disabled"
              >
                <el-icon><component :is="iconFor(child.key)" /></el-icon>
                <span>{{ child.label }}</span>
                <span v-if="child.stage" class="menu-stage">{{ child.stage }}</span>
              </el-menu-item>
            </el-sub-menu>
            <el-menu-item
              v-else
              :index="item.to ?? item.key"
              :disabled="item.disabled"
            >
              <el-icon><component :is="iconFor(item.key)" /></el-icon>
              <span>{{ item.label }}</span>
              <span v-if="item.stage" class="menu-stage">{{ item.stage }}</span>
            </el-menu-item>
          </template>
        </el-menu>

        <div class="aside-note">
          <p class="aside-note-title">当前阶段</p>
          <p>M1.7 前端：我的学习 · 章节进度（幂等上报）· 学习记录 · 教师学习概览。</p>
          <p class="aside-note-muted">
            进度以服务端合并为准（只前进不后退）；M2 AI 答疑已接入：检索增强回答 + 引用来源 + 置信度/兜底提示。
          </p>
        </div>
      </aside>

      <main class="app-main">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </main>
    </div>

    <footer class="app-footer">
      <span>CampusLearn AI · 前端 M1.5–M1.7 + M2 AI 答疑</span>
      <span class="footer-dot" aria-hidden="true">·</span>
      <span>前端路由仅做体验层权限，最终以服务端 401/403 为准</span>
    </footer>
  </div>
</template>

<style scoped>
.app-shell {
  display: flex;
  min-height: 100vh;
  flex-direction: column;
}

.app-header {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 12px clamp(16px, 3vw, 32px);
  background: rgb(255 255 255 / 88%);
  border-bottom: 1px solid var(--cl-border);
  backdrop-filter: blur(12px);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.brand-mark {
  display: grid;
  width: 38px;
  height: 38px;
  place-items: center;
  border-radius: 12px;
  background: linear-gradient(135deg, var(--cl-primary), var(--cl-accent));
  color: #fff;
  font-size: 20px;
  font-weight: 800;
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}

.brand-text strong {
  font-size: 16px;
  color: var(--cl-ink);
  letter-spacing: -0.01em;
}

.brand-text small {
  color: var(--cl-muted);
  font-size: 11px;
}

.header-nav {
  display: flex;
  gap: 6px;
  margin-right: auto;
}

.header-link {
  padding: 7px 14px;
  border-radius: 999px;
  color: var(--cl-muted);
  font-weight: 500;
  transition: background 0.15s ease, color 0.15s ease;
}

.header-link:hover {
  color: var(--cl-primary);
  background: var(--cl-primary-soft);
}

.header-link.is-active {
  color: var(--cl-primary);
  background: var(--cl-primary-soft);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.user-trigger {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 4px 10px 4px 4px;
  border: 1px solid var(--cl-border);
  border-radius: 999px;
  background: var(--cl-surface);
  color: var(--cl-text);
  cursor: pointer;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.user-trigger:hover {
  border-color: var(--el-color-primary-light-5);
  box-shadow: var(--cl-shadow-sm);
}

.user-avatar {
  background: linear-gradient(135deg, var(--cl-primary), var(--cl-accent));
  color: #fff;
  font-weight: 700;
}

.user-meta {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.15;
}

.user-meta strong {
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  color: var(--cl-ink);
}

.user-meta small {
  color: var(--cl-muted);
  font-size: 11px;
}

.user-caret {
  color: var(--cl-muted);
  font-size: 12px;
}

.app-body {
  display: flex;
  flex: 1;
  align-items: flex-start;
  gap: clamp(16px, 2.5vw, 28px);
  width: min(1280px, 100%);
  margin: 0 auto;
  padding: 24px clamp(16px, 3vw, 32px) 8px;
}

.app-aside {
  position: sticky;
  top: 86px;
  display: flex;
  width: 216px;
  flex: 0 0 216px;
  flex-direction: column;
  gap: 14px;
}

.side-menu {
  border: 1px solid var(--cl-border);
  border-radius: var(--cl-radius);
  background: var(--cl-surface);
  box-shadow: var(--cl-shadow-sm);
  overflow: hidden;
}

.side-menu :deep(.el-menu-item) {
  height: 44px;
  margin: 4px 8px;
  border-radius: 9px;
  color: var(--cl-text);
}

.side-menu :deep(.el-sub-menu__title) {
  height: 44px;
  margin: 4px 8px;
  border-radius: 9px;
  color: var(--cl-text);
}

.side-menu :deep(.el-sub-menu .el-menu-item) {
  height: 40px;
  margin: 2px 8px;
  padding-left: 34px;
  font-size: 13px;
}

.side-menu :deep(.el-menu-item.is-active) {
  background: var(--cl-primary-soft);
  color: var(--cl-primary);
  font-weight: 600;
}

.side-menu :deep(.el-menu-item.is-disabled) {
  opacity: 0.62;
}

.menu-stage {
  margin-left: auto;
  padding: 1px 6px;
  border-radius: 999px;
  background: #f1f5f9;
  color: var(--cl-muted);
  font-size: 10px;
  font-weight: 500;
}

.aside-note {
  padding: 14px;
  border: 1px dashed var(--cl-border);
  border-radius: var(--cl-radius);
  background: rgb(255 255 255 / 60%);
  color: var(--cl-text);
  font-size: 12px;
  line-height: 1.65;
  display: grid;
  gap: 6px;
}

.aside-note-title {
  color: var(--cl-ink);
  font-size: 12px;
  font-weight: 700;
}

.aside-note-muted {
  color: var(--cl-muted);
}

.app-main {
  min-width: 0;
  flex: 1;
}

.app-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 20px 16px 26px;
  color: var(--cl-muted);
  font-size: 12px;
}

.footer-dot {
  opacity: 0.6;
}

@media (max-width: 960px) {
  .app-aside {
    display: none;
  }

  .header-nav {
    display: none;
  }
}

@media (max-width: 640px) {
  .brand-text small {
    display: none;
  }

  .user-meta {
    display: none;
  }

  .app-header {
    gap: 12px;
  }
}
</style>
