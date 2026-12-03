import type {
  AiChatRequest,
  AiChatResponse,
  AiCitation,
  AiFaqItem,
  AiFallbackType,
  AiHotCourse
} from '@/api/ai'
import {
  ErrorCodes,
  isApiError,
  NETWORK_ERROR_CODE,
  toUserMessage
} from '@/api/errors'

/**
 * `/ai` 答疑页纯函数（校验/载荷/展示格式化/错误与兜底文案）。
 *
 * 2026-12-03 对话流改版后新增：页内消息模型与工厂、气泡展示派生函数；
 * 历史仅存在内存，不发给后端（后端仍单轮独立问答，契约不变）。
 *
 * 抽离为纯函数的原因（与 `views/learning/learningErrors.ts` 一致）：
 * - 页面模板只做渲染，展示口径集中一处便于单测与复用；
 * - 错误文案映射固定，**不把内部错误码/堆栈暴露给用户**（仅保留 traceId 供反馈）。
 */

/** 问题长度上限（`Implements.md` §6.1：question 1–1000）。 */
export const AI_QUESTION_MAX = 1000

/** 提问错误展示信息（页面内联 alert）。 */
export interface AiChatErrorInfo {
  title: string
  message: string
  /** 响应 traceId，便于用户反馈/排障（非错误码本身） */
  traceId?: string
}

/** 兜底提示（warning/info 两种语气；`FAQ`/`AI_BUSY`/`HOT_COURSE` 用 warning）。 */
export interface AiFallbackNotice {
  type: 'warning' | 'info'
  text: string
}

/** 兜底类型 → 中文标签（只用于标识，不展示枚举原值）。 */
const FALLBACK_TYPE_LABELS: Readonly<Record<AiFallbackType, string>> = {
  NONE: '正常回答',
  FAQ: 'FAQ 兜底',
  OLLAMA: '本地模型降级',
  HOT_COURSE: '热门课程兜底',
  AI_BUSY: 'AI 繁忙降级'
}

/** 各兜底类型的友好提示（§8.3 兜底矩阵）。 */
const FALLBACK_NOTICES: Readonly<Partial<Record<AiFallbackType, AiFallbackNotice>>> = {
  FAQ: {
    type: 'warning',
    text: '未检索到足够可靠的课程资料，以下为常见问题参考；建议结合课程内容或咨询教师。'
  },
  AI_BUSY: {
    type: 'warning',
    text: 'AI 服务当前繁忙，已为你准备热门课程参考；请稍后重试。'
  },
  HOT_COURSE: {
    type: 'warning',
    text: 'AI 服务暂不可用，本次为热门课程兜底建议；可稍后重试答疑。'
  },
  OLLAMA: {
    type: 'info',
    text: '主模型暂不可用，当前为本地模型的简化回答，仅供参考。'
  }
}

/** 未找到可靠内容（fallback=true 且 fallbackType=NONE）的统一提示。 */
const NOT_FOUND_NOTICE: AiFallbackNotice = {
  type: 'warning',
  text: '未找到可靠内容，建议换个问法或联系课程教师。'
}

/** 服务端兜底且未命中文档时的通用提示（空答案防御）。 */
const EMPTY_ANSWER_HINT = '未收到有效回答，请重试或换个问法。'

/** 问题校验：空/超长返回错误文案，合法返回 null（前端校验镜像后端 1001）。 */
export function validateAiQuestion(question: string): string | null {
  const trimmed = question.trim()
  if (trimmed.length === 0) {
    return '请输入你的问题（1–1000 字）'
  }
  if (question.length > AI_QUESTION_MAX) {
    return `问题不能超过 ${AI_QUESTION_MAX} 字，请精简后重试`
  }
  return null
}

/** 构造请求体：问题去首尾空白、恒非流式；课程 ID 仅接受正整数。 */
export function buildAiChatPayload(question: string, courseId?: number | null): AiChatRequest {
  const payload: AiChatRequest = { question: question.trim(), stream: false }
  if (typeof courseId === 'number' && Number.isInteger(courseId) && courseId > 0) {
    payload.courseId = courseId
  }
  return payload
}

function clampRatio(value: number | null | undefined): number | null {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return null
  }
  return Math.min(1, Math.max(0, value))
}

/** 置信度 0–1 → 百分比文案（非法值显示 `—`）。 */
export function formatConfidence(confidence: number | null | undefined): string {
  const ratio = clampRatio(confidence)
  return ratio === null ? '—' : `${Math.round(ratio * 100)}%`
}

/** 引用相似度 0–1 → 百分比文案（后端保留 4 位小数，展示取整）。 */
export function formatSimilarity(similarity: number | null | undefined): string {
  const ratio = clampRatio(similarity)
  return ratio === null ? '—' : `${Math.round(ratio * 100)}%`
}

/** 兜底类型 → 中文标签（未知/缺省显示 `—`）。 */
export function fallbackTypeLabel(fallbackType: AiFallbackType | null | undefined): string {
  if (!fallbackType) {
    return '—'
  }
  return FALLBACK_TYPE_LABELS[fallbackType] ?? '兜底回答'
}

/**
 * 根据兜底类型解析顶部提示；正常回答返回 null。
 *
 * `fallback=true` 但类型缺省/未知时按「未找到可靠内容」处理，避免无提示的静默兜底。
 */
export function resolveFallbackNotice(
  fallbackType: AiFallbackType | null | undefined,
  fallback: boolean
): AiFallbackNotice | null {
  if (fallbackType && FALLBACK_NOTICES[fallbackType]) {
    return FALLBACK_NOTICES[fallbackType] ?? null
  }
  if (fallback || (fallbackType !== undefined && fallbackType !== null && fallbackType !== 'NONE')) {
    return NOT_FOUND_NOTICE
  }
  return null
}

/** 兜底答案文本是否为空/占位（空结果降级展示，不白屏）。 */
export function hasUsableAiAnswer(response: AiChatResponse | null | undefined): boolean {
  return typeof response?.answer === 'string' && response.answer.trim().length > 0
}

/** 空答案提示文案。 */
export function emptyAnswerHint(): string {
  return EMPTY_ANSWER_HINT
}

/**
 * 请求失败 → 用户可读文案。
 *
 * 红线：不展示内部错误码/堆栈；traceId 保留供反馈。已知码给统一中文文案，
 * 未知码优先使用后端 `message`（契约要求可直接展示），再兜底默认文案。
 */
export function describeAiChatError(error: unknown): AiChatErrorInfo {
  if (!isApiError(error)) {
    return { title: '提问失败', message: '请求未完成，请稍后重试' }
  }

  const traceId = error.traceId
  switch (error.code) {
    case ErrorCodes.PARAM_INVALID:
      return {
        title: '问题不符合要求',
        message: `请确认问题为 1–${AI_QUESTION_MAX} 字后再试`,
        traceId
      }
    case ErrorCodes.LEARNING_NOT_ENTITLED:
      return {
        title: '暂无权使用该课程答疑',
        message:
          '当前账号暂无已开通的课程，或所选课程未开通学习；请先开通学习，或选择「不限课程」后重试',
        traceId
      }
    case ErrorCodes.RATE_LIMITED: {
      const wait =
        typeof error.retryAfter === 'number' && Number.isFinite(error.retryAfter) && error.retryAfter > 0
          ? Math.ceil(error.retryAfter)
          : null
      return {
        title: '提问过于频繁',
        message: wait === null ? '请稍后再试' : `请 ${wait} 秒后再试`,
        traceId
      }
    }
    case ErrorCodes.AI_UNAVAILABLE:
      return {
        title: 'AI 服务暂不可用',
        message: 'AI 服务正在恢复中，请稍后重试；你也可以先浏览课程内容',
        traceId
      }
    case ErrorCodes.AI_DEPENDENCY_TIMEOUT:
      return {
        title: 'AI 服务响应超时',
        message: '检索/生成耗时较长，请稍后重试',
        traceId
      }
    case ErrorCodes.INTERNAL_ERROR:
      return {
        title: '服务暂时异常',
        message: '服务内部异常，请稍后重试',
        traceId
      }
    case ErrorCodes.UNAUTHORIZED:
      return {
        title: '登录已失效',
        message: '请重新登录后再提问',
        traceId
      }
    case NETWORK_ERROR_CODE:
      // G5 MAJ-05：Axios 超时与网络不可达均为 NETWORK_ERROR_CODE，按超时细分友好文案
      // （「请求超时」而非「网络异常」，不展示 timeout/ECONNABORTED 技术细节）。
      return error.isTimeout
        ? {
            title: '请求超时',
            message: '回答耗时较长，请稍后重试',
            traceId
          }
        : {
            title: '网络异常',
            message: '请检查网络连接后重试',
            traceId
          }
    default:
      return {
        title: '提问失败',
        message: toUserMessage(error),
        traceId
      }
  }
}

// ---------------------------------------------------------------------------
// 对话流 UI（2026-12-03 改版，用户确认方案①：气泡消息 + 页内历史）
//
// **后端契约不变**：每轮仍只提交当前 question + 当前 courseId（可选）的单轮独立问答；
// 消息历史只存在于页面内存（刷新清空），**不会**作为多轮上下文发送给后端。
// ---------------------------------------------------------------------------

/** 气泡角色：用户问题 / AI 回答 / 系统提示或错误。 */
export type AiChatMessageRole = 'user' | 'assistant' | 'system'

/**
 * 页内对话消息（仅内存状态，刷新清空）。
 *
 * `content` 为气泡文本：user=问题、assistant=answer、system=统一中文提示；
 * assistant 额外携带结构化 `response`；`loading` 为请求中的占位气泡。
 */
export interface AiChatMessage {
  /** 页内自增 ID：仅用于列表 key 与 loading 气泡替换 */
  id: number
  role: AiChatMessageRole
  /** 气泡文本（answer 保留原换行；不使用 v-html） */
  content: string
  /** assistant 的结构化回答（引用/置信度/兜底/faqs/hotCourses 等） */
  response?: AiChatResponse
  /** assistant 请求中（loading 气泡，收到响应后被真实回答替换） */
  loading?: boolean
  /** system 错误气泡的 traceId（仅排障，不含内部错误码/堆栈） */
  traceId?: string
}

/** 空态标题（对话流首屏）。 */
export const AI_WELCOME_TITLE = '从一个课程问题开始'
/** 空态示例问题。 */
export const AI_WELCOME_HINT = '例如：这门课适合零基础吗？'
/** 页内历史说明（刷新清空；多轮会话持久化属 P1，页面需明示）。 */
export const AI_HISTORY_NOTE = '页内历史，刷新清空；多轮会话持久化为 P1'

/** 构造用户问题消息：去首尾空白，避免气泡展示多余空白。 */
export function createUserMessage(id: number, question: string): AiChatMessage {
  return { id, role: 'user', content: question.trim() }
}

/** 构造 AI 回答消息：`content` 取 answer（保留原换行），并携带结构化 response。 */
export function createAssistantMessage(id: number, response: AiChatResponse): AiChatMessage {
  return { id, role: 'assistant', content: response.answer ?? '', response }
}

/** 构造 AI 回答 loading 占位消息（成功后按 id 替换为真实回答）。 */
export function createAssistantLoadingMessage(id: number): AiChatMessage {
  return { id, role: 'assistant', content: '', loading: true }
}

/** 构造系统提示/错误消息：统一中文文案 + traceId（不含错误码/堆栈）。 */
export function createSystemMessage(id: number, error: AiChatErrorInfo): AiChatMessage {
  return {
    id,
    role: 'system',
    content: `${error.title}：${error.message}`,
    traceId: error.traceId
  }
}

/** 是否展示 FAQ 兜底块（`fallbackType=FAQ` 时展示 faqs[]）。 */
export function shouldShowFaqBlock(response: AiChatResponse | null | undefined): boolean {
  return response?.fallbackType === 'FAQ'
}

/** 是否展示「热门课程参考」块（`AI_BUSY`/`HOT_COURSE` 且 hotCourses 非空）。 */
export function shouldShowHotCourseBlock(response: AiChatResponse | null | undefined): boolean {
  if (!response) {
    return false
  }
  return (
    (response.fallbackType === 'AI_BUSY' || response.fallbackType === 'HOT_COURSE') &&
    (response.hotCourses?.length ?? 0) > 0
  )
}

/** 是否展示「浏览课程中心」入口（`AI_BUSY`/`HOT_COURSE` 业务侧降级）。 */
export function shouldShowCourseFallbackAction(
  response: AiChatResponse | null | undefined
): boolean {
  return response?.fallbackType === 'AI_BUSY' || response?.fallbackType === 'HOT_COURSE'
}

/** 是否展示「未返回引用」提示：无引用且非兜底（正常回答引用强制，不静默）。 */
export function shouldShowCitationEmptyHint(response: AiChatResponse | null | undefined): boolean {
  if (!response) {
    return false
  }
  return (response.citations?.length ?? 0) === 0 && !response.fallback
}

/** 是否展示答案元信息小字（model / latencyMs / traceId 任一存在）。 */
export function hasAssistantMeta(response: AiChatResponse | null | undefined): boolean {
  if (!response) {
    return false
  }
  return Boolean(response.model) || typeof response.latencyMs === 'number' || Boolean(response.traceId)
}

/** 对话气泡内的引用列表（无结构化回答时为空数组，便于模板统一渲染）。 */
export function assistantCitations(message: AiChatMessage): AiCitation[] {
  return message.response?.citations ?? []
}

/** 对话气泡内的 FAQ 列表（模板统一渲染，缺省为空数组）。 */
export function assistantFaqs(message: AiChatMessage): AiFaqItem[] {
  return message.response?.faqs ?? []
}

/** 对话气泡内的热门课程列表（模板统一渲染，缺省为空数组）。 */
export function assistantHotCourses(message: AiChatMessage): AiHotCourse[] {
  return message.response?.hotCourses ?? []
}
