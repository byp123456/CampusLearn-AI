/**
 * 运行环境开关（FE-mvp §5.9 / D-FE-04）。
 *
 * `VITE_APP_ENV` 在构建期替换：`.env.development` 为 `local`，`.env.production` 为 `production`。
 * 模拟支付入口（`POST /orders/{orderId}/mock-pay`）只在 `local` 后端注册，
 * 因此前端按钮必须由同一开关控制，生产构建不得出现入口。
 */

/** 构建期注入的环境标识；缺省按生产处理（宁可不显示模拟入口）。 */
export const APP_ENV: string = import.meta.env.VITE_APP_ENV ?? 'production'

/** 是否本地演示环境。 */
export function isLocalEnv(env: string = APP_ENV): boolean {
  return env === 'local'
}

/**
 * 是否展示「模拟支付」入口。
 *
 * 纯函数便于单测：`isMockPayEnabled('local') === true`，
 * 其余（production/development/空）一律 false。
 */
export function isMockPayEnabled(env: string = APP_ENV): boolean {
  return isLocalEnv(env)
}
