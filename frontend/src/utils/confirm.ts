import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

/**
 * 高风险操作二次确认（FE-mvp §5 / Implements.md §3.6、§4.5、§5.6、§10.4）。
 *
 * 冻结/注销用户、下架/强制下架课程、退款均为「二次确认 + 原因」类操作：
 * 后端要求 `confirm=true`（部分接口还要求 `reason`），前端统一封装，避免各页风格漂移。
 */

export interface ConfirmActionOptions {
  title: string
  message: string
  /** 确认按钮文案，默认「确认」 */
  confirmText?: string
  cancelText?: string
  /** 破坏性操作：文案与图标偏警示 */
  danger?: boolean
  /** 需要填写原因（弹出输入框） */
  requireReason?: boolean
  /** 原因是否必填（默认 false，契约中 reason 多为可选） */
  reasonRequired?: boolean
  reasonPlaceholder?: string
}

export interface ConfirmOutcome {
  confirmed: boolean
  /** 用户填写的原因（未填写为 ''） */
  reason: string
}

const DISMISS_MESSAGES = ['cancel', 'close']

function isDismissed(error: unknown): boolean {
  if (typeof error === 'string') {
    return DISMISS_MESSAGES.includes(error)
  }
  if (error instanceof Error) {
    return DISMISS_MESSAGES.includes(error.message)
  }
  return false
}

/**
 * 弹出二次确认；用户取消/关闭返回 `{confirmed:false}`，不抛异常。
 *
 * `requireReason` 为 true 时使用输入框（textarea，≤200 字，与契约 `reason` 上限一致）。
 */
export async function confirmAction(options: ConfirmActionOptions): Promise<ConfirmOutcome> {
  const confirmButtonText = options.confirmText ?? '确认'
  const cancelButtonText = options.cancelText ?? '取消'
  const type = options.danger ? 'warning' : 'info'

  if (!options.requireReason) {
    try {
      await ElMessageBox.confirm(options.message, options.title, {
        confirmButtonText,
        cancelButtonText,
        type,
        showClose: true
      })
      return { confirmed: true, reason: '' }
    } catch (error) {
      if (isDismissed(error)) {
        return { confirmed: false, reason: '' }
      }
      throw error
    }
  }

  try {
    const result = await ElMessageBox.prompt(options.message, options.title, {
      confirmButtonText,
      cancelButtonText,
      type,
      showClose: true,
      inputType: 'textarea',
      inputPlaceholder: options.reasonPlaceholder ?? '请填写原因（不超过 200 字）',
      inputValidator: (value: string) => {
        const text = (value ?? '').trim()
        if (options.reasonRequired && text.length === 0) {
          return '请填写操作原因'
        }
        if (text.length > 200) {
          return '原因不能超过 200 字'
        }
        return true
      }
    })
    return { confirmed: true, reason: (result.value ?? '').trim() }
  } catch (error) {
    if (isDismissed(error)) {
      return { confirmed: false, reason: '' }
    }
    throw error
  }
}
