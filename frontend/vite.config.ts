/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url'

import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'
import { defineConfig } from 'vitest/config'

/**
 * Vite 配置（F1）。
 *
 * - 开发期 `/api` 代理到后端 `http://127.0.0.1:8080`，前端不发跨域请求（FE-D1/FE-mvp §5.10）。
 * - Element Plus 通过 `unplugin-vue-components` 按需引入，避免整包进入产物（FE-mvp §6）。
 * - 单测与构建共用同一份 alias / 插件配置，保证 `@/` 在 Vitest 中一致可解析。
 */
export default defineConfig({
  plugins: [
    vue(),
    Components({
      dts: 'components.d.ts',
      dirs: [],
      resolvers: [ElementPlusResolver({ importStyle: 'css' })]
    })
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    chunkSizeWarningLimit: 1200
  },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.spec.ts'],
    css: false,
    restoreMocks: true,
    // 本机沙箱禁止子进程管道通信（spawn EPERM）；线程池不依赖 pipe，且与 CI 兼容。
    pool: 'threads',
    // Element Plus 的按需样式在组件测试中需要交给 Vite 处理（否则 Node 直接 import .css 报错）。
    server: {
      deps: {
        inline: ['element-plus']
      }
    }
  }
})
