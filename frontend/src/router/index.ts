import { createRouter, createWebHistory } from 'vue-router'

import { useAuthStore } from '@/stores/auth'
import { resolveRouteAccess } from './guard'
import { routes } from './routes'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  // 每次导航同步存储，顺带清理过期会话。
  auth.syncSession()
  return resolveRouteAccess(
    { fullPath: to.fullPath, meta: to.meta },
    { isAuthenticated: auth.isAuthenticated, role: auth.role }
  )
})

router.afterEach((to) => {
  const title = typeof to.meta.title === 'string' ? to.meta.title : ''
  document.title = title ? `${title} · CampusLearn AI` : 'CampusLearn AI'
})

export default router
