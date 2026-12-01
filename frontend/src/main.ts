import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router'
import { useAuthStore } from './stores/auth'
import { setUnauthorizedHandler } from './api/http'
import './styles/index.css'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)

/**
 * 401 统一处理（FE-mvp §5.1）：清 token → 跳登录并带上回跳地址。
 * 由 main.ts 注入，避免 Axios 层反向依赖 router/store。
 */
setUnauthorizedHandler(() => {
  const auth = useAuthStore(pinia)
  auth.clear()
  const current = router.currentRoute.value
  if (current.name === 'login') {
    return
  }
  void router.replace({
    name: 'login',
    query: { redirect: current.fullPath }
  })
})

app.mount('#app')
