import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'

import { isApiError } from '@/api/errors'

/** 统一消息提示，避免各页面重复拼装（Element Plus 按需引入：显式引入样式）。 */

export function notifySuccess(message: string): void {
  ElMessage.success({ message, duration: 2500, showClose: true })
}

export function notifyInfo(message: string): void {
  ElMessage.info({ message, duration: 3000, showClose: true })
}

export function notifyWarning(message: string): void {
  ElMessage.warning({ message, duration: 3500, showClose: true })
}

/** 错误提示：优先展示后端 message，参数校验错误附带字段明细。 */
export function notifyError(error: unknown, fallback = '操作失败，请稍后重试'): void {
  let message = fallback
  if (isApiError(error)) {
    message = error.detailText ? `${error.message}：${error.detailText}` : error.message
  } else if (error instanceof Error && error.message.trim()) {
    message = error.message
  }
  ElMessage.error({ message, duration: 4500, showClose: true })
}
