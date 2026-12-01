/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 后端 API 基地址；开发期默认走 Vite 代理 `/api/v1`（Implements.md §1.1）。 */
  readonly VITE_API_BASE_URL: string
  /** 运行环境标识：`local` 才暴露模拟支付入口（FE-mvp §5.9 / D-FE-04）。 */
  readonly VITE_APP_ENV: 'local' | 'production' | string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
