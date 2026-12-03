import { apiRequestWithMeta } from './http'

/**
 * M2 AI 答疑 API（`Implements.md` v1.4 §6.1 / `docs/spec/M2-ai-chat.md` §8.2–§8.3、§10）。
 *
 * 契约要点（字段冻结，前端不自造）：
 * - 路径 `POST /api/v1/ai/chat`（登录用户；本阶段仅非流式 `stream=false`）；
 * - 成功响应 `data`：`answer/citations[]/confidence/fallback/fallbackType/faqs[]`，
 *   降级时可能带 `circuitState`，正常回答回显 `model/latencyMs`（§6.1）；
 * - `fallbackType` 枚举：`NONE`/`FAQ`/`OLLAMA`/`HOT_COURSE`/`AI_BUSY`；
 * - 错误码沿用统一错误映射：`1001` 参数、`3003` 未开通/无权限、`6001` 限流、
 *   `7002` AI 不可用（极少见，正常降级走 200 + fallback），网络异常由 `http.ts` 归一。
 *
 * 所有请求复用 `http.ts` 的 axios 实例（token 注入、401 处理、`ApiError` 归一）；
 * 仅单请求覆盖超时（见 {@link AI_CHAT_TIMEOUT_MS}，不改全局实例默认值），
 * 页面只需要消费 `AiChatResponse` 或捕获 `ApiError`。
 */

/**
 * AI 答疑单请求超时（M2 G5 **MAJ-05** 修复）。
 *
 * 三层超时对齐（`docs/reviews/M2-review.md` M2-MAJ-05）：
 * - 前端 axios：本值 **30s**（全局默认 15s 不够：真实答疑实测 P95≈11.98s、单条最长 **16.235s**）；
 * - 业务单体 → ai-service：read **25s**（`campuslearn-core/src/main/resources/application.yml`）；
 * - ai-service → DashScope：read **20s**（`ai-service/src/main/resources/application.yml`）。
 *
 * 取 30s = 业务侧 25s + 网络/序列化余量，让「慢但正常」的长回答在浏览器侧正常展示，
 * 而不是先被前端 15s 判超时（用户本可看到答案）。
 */
export const AI_CHAT_TIMEOUT_MS = 30_000

/** §6.1 兜底类型枚举（M2 冻结，顺序与契约一致）。 */
export const AI_FALLBACK_TYPES = ['NONE', 'FAQ', 'OLLAMA', 'HOT_COURSE', 'AI_BUSY'] as const
export type AiFallbackType = (typeof AI_FALLBACK_TYPES)[number]

/** §6.1 请求体。 */
export interface AiChatRequest {
  /** 问题，1–1000 字（前端校验，后端 1001 兜底） */
  question: string
  /** 指定检索范围的课程；缺省 = 不限制课程 */
  courseId?: number
  /** 服务端生成并回传的会话 ID（TTL 30min；P1 会话历史未实现，前端不主动生成） */
  sessionId?: string
  /** 默认 false；本阶段仅非流式（P1 SSE 走 §6.3） */
  stream?: false
}

/**
 * §6.1 引用来源（引用强制：正常回答必须非空）。
 *
 * `similarity` 为余弦相似度（0–1，后端保留 4 位小数）；`snippet` 为原文摘要（≤200 字）。
 */
export interface AiCitation {
  documentId: number
  chunkId: number
  courseId: number
  title: string
  similarity: number
  snippet: string
}

/** §6.1 低置信 FAQ 兜底条目（仅 `fallbackType=FAQ` 时非空）。 */
export interface AiFaqItem {
  faqId: number
  question: string
  answer: string
}

/**
 * 业务侧降级附带的热门课程（T2.9 `fallbackType=AI_BUSY/HOT_COURSE` 时出现）。
 *
 * 字段对齐 `AiChatResponseVO.HotCourseVO`：`courseId/title/coverUrl`；
 * 正常回答与 ai-service 自身 FAQ/NONE 兜底不返回该字段（不扩大 §6.1 冻结字段集）。
 */
export interface AiHotCourse {
  courseId: number
  title: string
  coverUrl?: string | null
}

/** §6.1 成功响应 `data`。 */
export interface AiChatResponse {
  /** 答案文本（保留换行；兜底时为 FAQ/未找到说明文案） */
  answer: string
  /** 引用来源（兜底恒为空列表；正常回答无引用视为不合格） */
  citations: AiCitation[]
  /** 置信度（0–1，后端按 top1 相似度取 2 位小数；无检索结果时为 0） */
  confidence: number
  /** 是否兜底 */
  fallback: boolean
  /** 兜底类型；正常回答为 NONE */
  fallbackType: AiFallbackType
  /** 低置信 FAQ 列表（仅 fallbackType=FAQ 时非空；后端缺省时为 [] 或 null） */
  faqs?: AiFaqItem[] | null
  /** 业务侧降级附带的热门课程（仅 AI_BUSY/HOT_COURSE 时出现） */
  hotCourses?: AiHotCourse[] | null
  /** 业务侧/ai-service 熔断状态（降级响应可能出现，如 OPEN） */
  circuitState?: string | null
  /** 实际使用的模型名（兜底未调用模型时为 null） */
  model?: string | null
  /** 服务端计时（毫秒） */
  latencyMs?: number
  /** 会话 ID 回显（P1 预留） */
  sessionId?: string | null
  /**
   * 全链路 traceId。
   *
   * 契约中 traceId 位于统一响应体外层；`postAiChat` 会把它合并到返回对象，
   * 便于页面在成功结果中也展示（失败场景由 `ApiError.traceId` 提供）。
   */
  traceId?: string
}

/**
 * 发起非流式课程答疑（`POST /ai/chat`，AI-01~06）。
 *
 * 恒以 `stream=false` 提交（P1 SSE 未实现，避免误用未冻结的流式路径）；
 * 响应头/响应体的 traceId 合并进返回值，便于页面展示排障信息。
 *
 * @throws {ApiError} 1001/3003/6001/7002/网络异常等（由 `http.ts` 统一归一）
 */
export async function postAiChat(payload: AiChatRequest): Promise<AiChatResponse> {
  const result = await apiRequestWithMeta<AiChatResponse>({
    url: '/ai/chat',
    method: 'POST',
    data: { ...payload, stream: false },
    // G5 MAJ-05：单请求覆写 30s（全局实例仍为 15s），避免 16–25s 的慢正常回答在浏览器侧超时。
    timeout: AI_CHAT_TIMEOUT_MS
  })
  return {
    ...result.data,
    traceId: result.data?.traceId ?? result.meta.traceId
  }
}
