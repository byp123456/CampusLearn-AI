<script setup lang="ts">
import { computed, ref, watch, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ChatDotRound, ChatLineSquare, Close, Collection, DataAnalysis, Document, List, MagicStick, Menu, Notebook, Reading, SwitchButton, Tickets, User } from '@element-plus/icons-vue'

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
const mobileMenuOpen = ref(false)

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

function isMenuLinkActive(target?: string): boolean {
  return Boolean(target && (route.path === target || route.path.startsWith(`${target}/`)))
}

function closeMobileMenu(): void {
  mobileMenuOpen.value = false
}

watch(
  () => route.fullPath,
  () => closeMobileMenu()
)
</script>

<template>
  <div class="app-shell">
    <a class="skip-link" href="#main-content">跳到主要内容</a>

    <header class="app-header">
      <el-button
        class="mobile-menu-trigger"
        text
        circle
        :icon="Menu"
        aria-label="打开主导航"
        aria-controls="mobile-main-navigation"
        :aria-expanded="mobileMenuOpen"
        data-test="mobile-nav-trigger"
        @click="mobileMenuOpen = true"
      />

      <router-link class="brand" to="/courses" aria-label="CampusLearn AI 首页">
        <span class="brand-mark" aria-hidden="true">C</span>
        <span class="brand-text">
          <strong>CampusLearn AI</strong>
          <small>AI 增强校园学习平台</small>
        </span>
      </router-link>

      <nav class="header-nav" aria-label="主导航">
        <router-link
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/courses') }"
          :aria-current="route.path.startsWith('/courses') ? 'page' : undefined"
          to="/courses"
        >
          课程中心
        </router-link>
        <router-link
          v-if="auth.isAuthenticated"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/learning') }"
          :aria-current="route.path.startsWith('/learning') ? 'page' : undefined"
          to="/learning"
        >
          我的学习
        </router-link>
        <router-link
          v-if="auth.isAuthenticated"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/ai') }"
          :aria-current="route.path.startsWith('/ai') ? 'page' : undefined"
          to="/ai"
        >
          AI 答疑
        </router-link>
        <router-link
          v-if="auth.hasAnyRole(['STUDENT', 'ADMIN'])"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/orders') }"
          :aria-current="route.path.startsWith('/orders') ? 'page' : undefined"
          to="/orders"
        >
          我的订单
        </router-link>
        <router-link
          v-if="auth.isAdminLike"
          class="header-link"
          :class="{ 'is-active': route.path.startsWith('/admin') }"
          :aria-current="route.path.startsWith('/admin') ? 'page' : undefined"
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

    <el-drawer
      v-model="mobileMenuOpen"
      class="mobile-nav-drawer"
      direction="ltr"
      size="min(88vw, 360px)"
      :with-header="false"
      :lock-scroll="true"
      append-to-body
    >
      <div class="mobile-nav-panel">
        <div class="mobile-nav-head">
          <router-link class="brand" to="/courses" @click="closeMobileMenu">
            <span class="brand-mark" aria-hidden="true">C</span>
            <span class="brand-text">
              <strong>CampusLearn AI</strong>
              <small>AI 增强校园学习平台</small>
            </span>
          </router-link>
          <el-button
            text
            circle
            :icon="Close"
            aria-label="关闭主导航"
            data-test="mobile-nav-close"
            @click="closeMobileMenu"
          />
        </div>

        <nav id="mobile-main-navigation" class="mobile-nav-links" aria-label="移动端主导航">
          <template v-for="item in menuItems" :key="item.key">
            <div v-if="item.children && item.children.length > 0" class="mobile-nav-group">
              <p class="mobile-nav-group-label">{{ item.label }}</p>
              <router-link
                v-for="child in item.children"
                :key="child.key"
                class="mobile-nav-link is-child"
                :class="{ 'is-active': isMenuLinkActive(child.to) }"
                :to="child.to ?? '/courses'"
                :aria-current="isMenuLinkActive(child.to) ? 'page' : undefined"
                @click="closeMobileMenu"
              >
                <el-icon><component :is="iconFor(child.key)" /></el-icon>
                <span>{{ child.label }}</span>
              </router-link>
            </div>
            <router-link
              v-else
              class="mobile-nav-link"
              :class="{ 'is-active': isMenuLinkActive(item.to) }"
              :to="item.to ?? '/courses'"
              :aria-current="isMenuLinkActive(item.to) ? 'page' : undefined"
              @click="closeMobileMenu"
            >
              <el-icon><component :is="iconFor(item.key)" /></el-icon>
              <span>{{ item.label }}</span>
            </router-link>
          </template>
        </nav>

        <div class="mobile-account">
          <template v-if="auth.isAuthenticated">
            <div class="mobile-account-identity">
              <el-avatar :size="38" class="user-avatar">{{ auth.displayName.slice(0, 1).toUpperCase() }}</el-avatar>
              <span>
                <strong>{{ auth.displayName }}</strong>
                <small>{{ ROLE_LABELS[auth.role] }}</small>
              </span>
            </div>
            <div class="mobile-account-actions">
              <el-button @click="handleCommand('profile')">个人资料</el-button>
              <el-button :loading="loggingOut" :icon="SwitchButton" @click="handleLogout">退出登录</el-button>
            </div>
          </template>
          <template v-else>
            <el-button
              @click="router.push({ name: 'login', query: { redirect: route.fullPath } })"
            >
              登录
            </el-button>
            <el-button type="primary" @click="router.push({ name: 'register' })">
              免费注册
            </el-button>
          </template>
        </div>
      </div>
    </el-drawer>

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
      </aside>

      <main id="main-content" class="app-main" tabindex="-1">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </main>
    </div>

    <footer class="app-footer">
      <span>CampusLearn AI</span>
      <span class="footer-dot" aria-hidden="true">·</span>
      <span>课程、学习进度与答疑在同一个账号里</span>
    </footer>
  </div>
</template>

<style scoped>
.app-shell {
  display: flex;
  min-height: 100vh;
  flex-direction: column;
}

.skip-link {
  position: fixed;
  top: 8px;
  left: 8px;
  z-index: calc(var(--cl-z-header) + 20);
  padding: 10px 14px;
  border-radius: var(--cl-radius-sm);
  background: var(--cl-ink);
  color: var(--cl-surface);
  font-weight: 600;
  transform: translateY(calc(-100% - 16px));
  transition: transform 0.16s ease;
}

.skip-link:focus-visible {
  transform: translateY(0);
}

.app-header {
  position: sticky;
  top: 0;
  z-index: var(--cl-z-header);
  display: flex;
  align-items: center;
  gap: 20px;
  min-height: 66px;
  padding: 10px clamp(16px, 3vw, 32px);
  background: var(--cl-header-bg);
  border-bottom: 1px solid var(--cl-border);
  backdrop-filter: blur(12px);
}

.mobile-menu-trigger {
  display: none;
  width: 44px;
  height: 44px;
  flex: 0 0 44px;
  color: var(--cl-ink);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  min-height: 44px;
}

.brand-mark {
  display: grid;
  width: 38px;
  height: 38px;
  place-items: center;
  border-radius: var(--cl-radius);
  background: linear-gradient(135deg, var(--cl-primary), var(--cl-accent));
  color: var(--cl-surface);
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
  display: inline-flex;
  align-items: center;
  min-height: 40px;
  padding: 7px 14px;
  border-radius: var(--cl-radius-sm);
  color: var(--cl-muted);
  font-weight: 500;
  transition: background-color 0.16s ease, color 0.16s ease;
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
  min-height: 44px;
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
  color: var(--cl-surface);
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
  background: var(--cl-surface-subtle);
  color: var(--cl-muted);
  font-size: 10px;
  font-weight: 500;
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

.mobile-nav-panel {
  display: flex;
  min-height: 100%;
  flex-direction: column;
  gap: 24px;
}

.mobile-nav-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--cl-border);
}

.mobile-nav-links {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 6px;
}

.mobile-nav-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 12px;
}

.mobile-nav-group-label {
  padding: 0 12px 6px;
  color: var(--cl-muted);
  font-size: 12px;
  font-weight: 600;
}

.mobile-nav-link {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 48px;
  padding: 10px 12px;
  border-radius: var(--cl-radius-sm);
  color: var(--cl-text);
  font-weight: 500;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.mobile-nav-link.is-child {
  margin-left: 16px;
  font-size: 14px;
}

.mobile-nav-link:hover {
  background: var(--cl-surface-subtle);
  color: var(--cl-primary);
}

.mobile-nav-link.is-active {
  background: var(--cl-primary-soft);
  color: var(--cl-primary);
  font-weight: 600;
}

.mobile-account {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-top: 18px;
  border-top: 1px solid var(--cl-border);
}

.mobile-account-identity {
  display: flex;
  align-items: center;
  gap: 12px;
}

.mobile-account-identity > span {
  display: flex;
  min-width: 0;
  flex-direction: column;
}

.mobile-account-identity strong {
  overflow: hidden;
  color: var(--cl-ink);
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mobile-account-identity small {
  color: var(--cl-muted);
  font-size: 12px;
}

.mobile-account-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.mobile-account-actions :deep(.el-button) {
  width: 100%;
  min-height: 44px;
  margin: 0;
}

@media (max-width: 960px) {
  .app-aside {
    display: none;
  }

  .header-nav {
    display: none;
  }

  .mobile-menu-trigger {
    display: inline-flex;
  }

  .app-header {
    gap: 12px;
  }

  .header-actions {
    margin-left: auto;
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
    min-height: 62px;
    gap: 8px;
  }

  .brand {
    gap: 8px;
  }

  .brand-mark {
    width: 34px;
    height: 34px;
    border-radius: var(--cl-radius-sm);
  }

  .brand-text strong {
    font-size: 14px;
  }

  .header-actions {
    gap: 2px;
  }

  .header-actions :deep(.el-button) {
    min-height: 44px;
    padding-inline: 10px;
  }
}
</style>
