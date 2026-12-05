<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ChatDotRound, Plus, Promotion } from '@element-plus/icons-vue'

import { postAiChat, type AiChatResponse } from '@/api/ai'
import { fetchCourses } from '@/api/course'
import { PAGE_SIZE_MAX, type CourseSummary } from '@/api/types'
import {
  AI_HISTORY_NOTE,
  AI_QUESTION_MAX,
  AI_WELCOME_HINT,
  AI_WELCOME_TITLE,
  assistantCitations,
  assistantFaqs,
  assistantHotCourses,
  buildAiChatPayload,
  createAssistantLoadingMessage,
  createAssistantMessage,
  createSystemMessage,
  createUserMessage,
  describeAiChatError,
  emptyAnswerHint,
  fallbackTypeLabel,
  formatConfidence,
  formatSimilarity,
  hasAssistantMeta,
  hasUsableAiAnswer,
  resolveFallbackNotice,
  shouldShowCitationEmptyHint,
  shouldShowCourseFallbackAction,
  shouldShowFaqBlock,
  shouldShowHotCourseBlock,
  validateAiQuestion,
  type AiChatMessage,
  type AiFallbackNotice
} from './aiChat'

/**
 * M2 T2.13 `/ai` 答疑页 —— 2026-12-03 对话流改版（用户确认方案①）。
 *
 * - **单轮契约不变**：每轮发送只提交当前 `question` + 当前 `courseId`（可选）到
 *   `POST /ai/chat`（`stream=false`）；页内消息历史**不会**发给后端；
 * - **页内历史**：消息列表仅存内存（刷新清空），页面标注「页内历史，刷新清空；
 *   多轮会话持久化为 P1」；
 * - **气泡**：用户问题右侧、AI 回答左侧（answer 保留换行，不 v-html）、
 *   系统错误/提示中性气泡；提交后立即插入用户气泡 + AI loading 气泡，
 *   成功替换为回答、失败替换为 system 错误气泡；
 * - **回答内容**：置信度/兜底标签 + 引用（标题/相似度/可折叠片段）+ FAQ +
 *   热门课程（router-link 跳课程详情）+ OLLAMA/NONE 通用兜底 + model/latencyMs；
 * - **交互**：新对话清空历史（保留课程选择）；Enter/Ctrl/⌘+Enter 发送、
 *   Shift+Enter 换行；空输入/超长校验；发送中禁止重复提交；自动滚动到最新；
 * - **错误**：1001/3003/6001/7002/网络/401 统一中文文案（不展示内部错误码/堆栈，
 *   保留 traceId），错误后仍可继续提问。
 */

const courseId = ref<number | '' | undefined>(undefined)
const courseOptions = ref<CourseSummary[]>([])
const coursesLoading = ref(false)
const coursesFailed = ref(false)

const draft = ref('')
const messages = ref<AiChatMessage[]>([])
const submitting = ref(false)
const validationError = ref('')
const messageListRef = ref<HTMLElement | null>(null)

/** 页内消息自增 ID（仅列表 key / loading 气泡替换）。 */
let messageSeq = 0
/** 请求序号：快速连续提问/新对话时丢弃过期响应。 */
let requestSeq = 0

const selectedCourseId = computed<number | undefined>(() =>
  typeof courseId.value === 'number' ? courseId.value : undefined
)
const hasMessages = computed(() => messages.value.length > 0)

/** 课程选项：取第一页 100 门（接口上限）；失败降级为空列表，不阻塞提问。 */
async function loadCourses(): Promise<void> {
  coursesLoading.value = true
  coursesFailed.value = false
  try {
    const page = await fetchCourses({ page: 1, pageSize: PAGE_SIZE_MAX })
    courseOptions.value = page.records ?? []
  } catch {
    courseOptions.value = []
    coursesFailed.value = true
  } finally {
    coursesLoading.value = false
  }
}

function handleDraftInput(): void {
  if (validationError.value) {
    validationError.value = ''
  }
}

/** Enter 发送、Shift+Enter 换行、Ctrl/⌘+Enter 也发送；输入法组合中的 Enter 不发送。 */
function handleComposerKeydown(event: Event): void {
  const keyEvent = event as KeyboardEvent
  if (keyEvent.key !== 'Enter' || keyEvent.isComposing) {
    return
  }
  if (keyEvent.shiftKey) {
    return
  }
  event.preventDefault()
  void submit()
}

/** 自动滚动到最新消息（消息区占满余高，避免新回答在视口外）。 */
async function scrollToLatest(): Promise<void> {
  await nextTick()
  const list = messageListRef.value
  if (list) {
    list.scrollTop = list.scrollHeight
  }
}

function replaceMessage(id: number, next: AiChatMessage): void {
  const index = messages.value.findIndex((message) => message.id === id)
  if (index === -1) {
    return
  }
  messages.value.splice(index, 1, next)
}

function noticeOf(message: AiChatMessage): AiFallbackNotice | null {
  return message.response
    ? resolveFallbackNotice(message.response.fallbackType, message.response.fallback)
    : null
}

/**
 * 发送当前问题：校验 → 立即插入用户气泡 + AI loading 气泡 → 单轮请求 →
 * 成功替换为回答气泡 / 失败替换为 system 错误气泡（历史保留，可继续提问）。
 */
async function submit(): Promise<void> {
  if (submitting.value) {
    return
  }
  const invalid = validateAiQuestion(draft.value)
  validationError.value = invalid ?? ''
  if (invalid) {
    return
  }

  const question = draft.value.trim()
  const userMessage = createUserMessage(++messageSeq, question)
  const loadingMessage = createAssistantLoadingMessage(++messageSeq)
  messages.value.push(userMessage, loadingMessage)
  draft.value = ''
  submitting.value = true
  void scrollToLatest()

  const seq = ++requestSeq
  try {
    // 契约不变：只发当前单轮 question + 当前 courseId（可选），不发历史
    const response: AiChatResponse = await postAiChat(
      buildAiChatPayload(question, selectedCourseId.value)
    )
    if (seq !== requestSeq) {
      return
    }
    replaceMessage(loadingMessage.id, createAssistantMessage(++messageSeq, response))
  } catch (error) {
    if (seq !== requestSeq) {
      return
    }
    replaceMessage(loadingMessage.id, createSystemMessage(++messageSeq, describeAiChatError(error)))
  } finally {
    if (seq === requestSeq) {
      submitting.value = false
      void scrollToLatest()
    }
  }
}

/** 新对话：清空页内历史（保留课程选择），回到空态欢迎语。 */
function startNewConversation(): void {
  if (submitting.value) {
    return
  }
  requestSeq += 1
  messages.value = []
  draft.value = ''
  validationError.value = ''
  void scrollToLatest()
}

onMounted(() => {
  void loadCourses()
})
</script>

<template>
  <div class="page ai-chat">
    <div class="page-header">
      <div>
        <h1 class="page-title">AI 答疑</h1>
        <p class="page-subtitle">
          回答会附带课程资料引用与置信度；资料不足时给出提示，不编造答案。
        </p>
      </div>
      <el-tag type="success" effect="plain" round>引用可核对</el-tag>
    </div>

    <section class="chat-shell surface" aria-label="AI 答疑对话">
      <div class="chat-toolbar">
        <div class="toolbar-field">
          <label class="toolbar-label" for="ai-course-select">课程范围</label>
          <el-select
            id="ai-course-select"
            v-model="courseId"
            class="course-select"
            placeholder="不限课程（全部课程）"
            clearable
            :loading="coursesLoading"
            :disabled="coursesLoading"
            aria-label="课程范围"
            data-test="ai-course-select"
          >
            <el-option
              v-for="course in courseOptions"
              :key="course.courseId"
              :label="course.title"
              :value="course.courseId"
            />
          </el-select>
          <p v-if="coursesFailed" class="course-fail-hint" data-test="ai-course-load-hint">
            课程列表加载失败，不影响提问：保持「不限课程」即可直接提问。
          </p>
        </div>
        <div class="toolbar-side">
          <span class="history-hint" data-test="ai-history-hint">{{ AI_HISTORY_NOTE }}</span>
          <el-button
            :icon="Plus"
            :disabled="!hasMessages || submitting"
            data-test="ai-new-chat"
            @click="startNewConversation"
          >
            新对话
          </el-button>
        </div>
      </div>

      <div
        ref="messageListRef"
        class="message-scroll"
        role="log"
        aria-live="polite"
        aria-label="对话消息"
        data-test="ai-messages"
      >
        <div v-if="!hasMessages" class="chat-welcome" data-test="ai-welcome">
          <span class="welcome-icon" aria-hidden="true">
            <el-icon :size="26"><ChatDotRound /></el-icon>
          </span>
          <h2 class="welcome-title">{{ AI_WELCOME_TITLE }}</h2>
          <p class="welcome-copy">{{ AI_WELCOME_HINT }}</p>
          <ul class="welcome-tips">
            <li>回答会附带引用来源（资料标题 / 匹配度 / 原文片段），便于核对。</li>
            <li>资料不足时给出常见问题或「未找到可靠内容」提示，不编造答案。</li>
            <li>选择具体课程可缩小检索范围；默认「不限课程」。</li>
          </ul>
        </div>

        <div
          v-for="message in messages"
          :key="message.id"
          class="message-row"
          :class="`is-${message.role}`"
          :data-test="`ai-message-${message.role}`"
        >
          <!-- AI 回答中：loading 气泡 -->
          <div
            v-if="message.role === 'assistant' && message.loading"
            class="bubble bubble-assistant bubble-loading"
            aria-busy="true"
            data-test="ai-loading"
          >
            <span class="typing-dots" aria-hidden="true">
              <span class="typing-dot" />
              <span class="typing-dot" />
              <span class="typing-dot" />
            </span>
            <span class="muted loading-text">正在检索课程资料并生成回答…</span>
          </div>

          <!-- AI 结构化回答气泡 -->
          <div
            v-else-if="message.role === 'assistant' && message.response"
            class="bubble bubble-assistant"
            data-test="ai-answer-bubble"
          >
            <header class="bubble-head">
              <span class="bubble-role">AI 回答</span>
              <div class="bubble-tags">
                <el-tag
                  :type="message.response?.fallback ? 'info' : 'success'"
                  effect="plain"
                  size="small"
                >
                  置信度 {{ formatConfidence(message.response?.confidence) }}
                </el-tag>
                <el-tag
                  v-if="message.response?.fallback"
                  type="warning"
                  effect="plain"
                  size="small"
                >
                  {{ fallbackTypeLabel(message.response?.fallbackType) }}
                </el-tag>
                <el-tag
                  v-if="message.response?.circuitState === 'OPEN'"
                  type="danger"
                  effect="plain"
                  size="small"
                >
                  服务熔断中
                </el-tag>
              </div>
            </header>

            <el-alert
              v-if="noticeOf(message)"
              class="bubble-alert"
              :type="noticeOf(message)?.type ?? 'warning'"
              :title="noticeOf(message)?.text ?? ''"
              :closable="false"
              show-icon
              data-test="ai-fallback-notice"
            />

            <p
              v-if="hasUsableAiAnswer(message.response)"
              class="bubble-text answer-text"
              data-test="ai-answer"
            >
              {{ message.content }}
            </p>
            <el-alert
              v-else
              class="bubble-alert"
              type="warning"
              :title="emptyAnswerHint()"
              :closable="false"
              show-icon
              data-test="ai-empty-answer"
            />

            <section
              v-if="shouldShowFaqBlock(message.response)"
              class="bubble-section"
              data-test="ai-faq-list"
            >
              <h3 class="bubble-section-title">常见问题参考</h3>
              <p v-if="assistantFaqs(message).length === 0" class="muted bubble-hint">
                暂未匹配到常见问题，建议联系课程教师或换个问法。
              </p>
              <ul v-else class="faq-list">
                <li v-for="faq in assistantFaqs(message)" :key="faq.faqId" class="faq-item">
                  <p class="faq-question">{{ faq.question }}</p>
                  <p class="faq-answer">{{ faq.answer }}</p>
                </li>
              </ul>
            </section>

            <section
              v-if="shouldShowHotCourseBlock(message.response)"
              class="bubble-section"
              data-test="ai-hot-courses"
            >
              <h3 class="bubble-section-title">热门课程参考</h3>
              <ul class="hot-course-list">
                <li v-for="course in assistantHotCourses(message)" :key="course.courseId">
                  <router-link
                    class="hot-course-link"
                    :to="{ name: 'course-detail', params: { id: course.courseId } }"
                    data-test="ai-hot-course-link"
                  >
                    {{ course.title }}
                  </router-link>
                </li>
              </ul>
            </section>

            <p v-if="shouldShowCourseFallbackAction(message.response)" class="bubble-hint">
              <router-link class="inline-link" :to="{ name: 'courses' }" data-test="ai-course-link">
                浏览课程中心
              </router-link>
            </p>

            <section
              v-if="assistantCitations(message).length > 0"
              class="bubble-section citations"
              data-test="ai-citations"
            >
              <h3 class="bubble-section-title">
                引用来源（{{ assistantCitations(message).length }}）
              </h3>
              <ol class="citation-list">
                <li
                  v-for="(citation, index) in assistantCitations(message)"
                  :key="`${citation.documentId}-${citation.chunkId}-${index}`"
                  class="citation-item"
                >
                  <details class="citation-details">
                    <summary class="citation-summary">
                      <span class="citation-index">[{{ index + 1 }}]</span>
                      <span class="citation-title">{{ citation.title }}</span>
                      <el-tag type="info" effect="plain" size="small">
                        相似度 {{ formatSimilarity(citation.similarity) }}
                      </el-tag>
                    </summary>
                    <p class="citation-snippet">{{ citation.snippet }}</p>
                    <p class="muted citation-ids">
                      文档 {{ citation.documentId }} · 分片 {{ citation.chunkId }} · 课程
                      {{ citation.courseId }}
                    </p>
                  </details>
                </li>
              </ol>
            </section>
            <p
              v-else-if="shouldShowCitationEmptyHint(message.response)"
              class="muted bubble-hint"
              data-test="ai-citations-empty"
            >
              未返回引用来源：正常回答应附带引用，请结合课程资料谨慎参考。
            </p>

            <p
              v-if="hasAssistantMeta(message.response)"
              class="muted bubble-meta"
              data-test="ai-message-meta"
            >
              <template v-if="message.response?.model">模型 {{ message.response?.model }}</template>
              <template v-if="typeof message.response?.latencyMs === 'number'">
                · 耗时 {{ message.response?.latencyMs }} ms
              </template>
              <template v-if="message.response?.traceId">
                · traceId {{ message.response?.traceId }}
              </template>
            </p>

            <p class="bubble-footnote muted">
              回答基于课程资料生成，如与原文不一致，请以课程资料或教师说明为准。
            </p>
          </div>

          <!-- 用户问题气泡 -->
          <div v-else-if="message.role === 'user'" class="bubble bubble-user">
            <p class="bubble-text" data-test="ai-user-question">{{ message.content }}</p>
          </div>

          <!-- 系统提示/错误气泡 -->
          <div v-else class="bubble bubble-system">
            <p class="bubble-text" role="alert">{{ message.content }}</p>
            <p v-if="message.traceId" class="trace-hint">
              traceId：<code>{{ message.traceId }}</code>（反馈时请提供）
            </p>
          </div>
        </div>
      </div>

      <form class="composer" aria-label="发送问题" @submit.prevent="submit">
        <div class="composer-main">
          <label class="composer-label" for="ai-question">你的问题</label>
          <el-input
            id="ai-question"
            v-model="draft"
            type="textarea"
            :rows="2"
            :maxlength="AI_QUESTION_MAX"
            resize="none"
            placeholder="输入你的课程问题，Enter 发送，Shift+Enter 换行"
            aria-label="你的问题"
            data-test="ai-question"
            @input="handleDraftInput"
            @keydown="handleComposerKeydown"
          />
          <div class="composer-meta">
            <span class="muted" data-test="ai-char-count">
              已输入 {{ draft.length }} / {{ AI_QUESTION_MAX }} 字
            </span>
            <span class="muted">Enter 发送 · Shift+Enter 换行 · Ctrl/⌘+Enter 也可发送</span>
          </div>
          <p v-if="validationError" class="field-error" role="alert" data-test="ai-validation">
            {{ validationError }}
          </p>
        </div>
        <el-button
          type="primary"
          class="composer-send"
          :icon="Promotion"
          :loading="submitting"
          :disabled="submitting"
          data-test="ai-submit"
          @click="submit"
        >
          {{ submitting ? '回答中…' : '发送' }}
        </el-button>
      </form>
    </section>
  </div>
</template>

<style scoped>
.ai-chat {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* --------------------------------- 对话容器 --------------------------------- */

.chat-shell {
  display: flex;
  flex-direction: column;
  height: clamp(440px, calc(100vh - 330px), 840px);
  overflow: hidden;
}

.chat-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 10px 16px;
  padding: 12px clamp(12px, 2vw, 18px);
  border-bottom: 1px solid var(--cl-border);
  background: linear-gradient(180deg, var(--cl-surface-subtle), var(--cl-surface));
}

.toolbar-field {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.toolbar-label {
  color: var(--cl-ink);
  font-size: 13px;
  font-weight: 600;
}

.course-select {
  width: min(320px, 100%);
}

.course-fail-hint {
  flex-basis: 100%;
  font-size: 12px;
  color: var(--cl-warning);
}

.toolbar-side {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-left: auto;
}

.history-hint {
  color: var(--cl-muted);
  font-size: 12px;
}

/* --------------------------------- 消息滚动区 ------------------------------- */

.message-scroll {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 14px;
  min-height: 0;
  padding: 18px clamp(12px, 2vw, 22px);
  overflow-y: auto;
  overscroll-behavior: contain;
  scroll-behavior: smooth;
  background: var(--cl-surface-subtle);
}

.chat-welcome {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  max-width: 560px;
  margin: auto;
  padding: 20px 16px;
  text-align: center;
}

.welcome-icon {
  display: grid;
  width: 56px;
  height: 56px;
  place-items: center;
  margin-bottom: 2px;
  border-radius: 18px;
  background: linear-gradient(135deg, var(--cl-primary-soft), var(--cl-accent-soft));
  color: var(--cl-primary);
}

.welcome-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.welcome-copy {
  color: var(--cl-text);
  font-size: 14px;
}

.welcome-tips {
  display: grid;
  gap: 4px;
  margin-top: 6px;
  color: var(--cl-muted);
  font-size: 12px;
  text-align: left;
}

/* ----------------------------------- 气泡 ---------------------------------- */

.message-row {
  display: flex;
  width: 100%;
  justify-content: flex-start;
}

.message-row.is-user {
  justify-content: flex-end;
}

.bubble {
  display: flex;
  max-width: min(78%, 780px);
  flex-direction: column;
  gap: 8px;
  padding: 12px 16px;
  border: 1px solid var(--cl-border);
  border-radius: 16px;
  background: var(--cl-surface);
  box-shadow: var(--cl-shadow-sm);
}

.bubble-assistant {
  border-radius: 16px 16px 16px 4px;
}

.bubble-user {
  max-width: min(78%, 640px);
  border-color: transparent;
  border-radius: 16px 16px 4px 16px;
  background: linear-gradient(135deg, var(--cl-primary-dark), var(--cl-primary));
}

.bubble-system {
  border-color: var(--cl-border-strong);
  border-radius: 4px 16px 16px;
  background: var(--cl-surface-subtle);
  box-shadow: none;
}

.bubble-loading {
  flex-direction: row;
  align-items: center;
  gap: 10px;
}

.typing-dots {
  display: inline-flex;
  gap: 4px;
}

.typing-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--cl-primary);
  animation: typing-bounce 1.1s infinite ease-in-out;
}

.typing-dot:nth-child(2) {
  animation-delay: 0.15s;
}

.typing-dot:nth-child(3) {
  animation-delay: 0.3s;
}

.loading-text {
  font-size: 13px;
}

@keyframes typing-bounce {
  0%,
  80%,
  100% {
    opacity: 0.45;
    transform: translateY(0);
  }

  40% {
    opacity: 1;
    transform: translateY(-4px);
  }
}

.bubble-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.bubble-role {
  color: var(--cl-primary);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.bubble-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.bubble-text {
  color: var(--cl-text);
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

.bubble-user .bubble-text {
  color: var(--cl-surface);
}

.answer-text {
  color: var(--cl-ink);
  font-size: 15px;
}

.bubble-alert {
  padding: 6px 10px;
}

.bubble-alert :deep(.el-alert__title) {
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
}

.bubble-section {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: 8px;
  border-top: 1px dashed var(--cl-border);
}

.bubble-section-title {
  color: var(--cl-ink);
  font-size: 13px;
  font-weight: 700;
}

.bubble-hint {
  color: var(--cl-muted);
  font-size: 12px;
}

.bubble-meta {
  font-size: 11px;
}

.bubble-footnote {
  padding-top: 6px;
  border-top: 1px dashed var(--cl-border);
  font-size: 11px;
}

/* --------------------------------- 兜底内容 -------------------------------- */

.faq-list {
  display: grid;
  gap: 8px;
}

.faq-item {
  padding: 10px 12px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: var(--cl-surface-subtle);
}

.faq-question {
  color: var(--cl-ink);
  font-size: 13px;
  font-weight: 600;
}

.faq-answer {
  margin-top: 3px;
  color: var(--cl-text);
  font-size: 13px;
  white-space: pre-wrap;
  word-break: break-word;
}

.hot-course-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.hot-course-link {
  display: inline-flex;
  padding: 3px 12px;
  border: 1px solid var(--cl-border-strong);
  border-radius: 999px;
  background: var(--cl-primary-soft);
  color: var(--cl-primary);
  font-size: 13px;
  font-weight: 600;
  transition: background 0.15s ease;
}

.hot-course-link:hover {
  background: var(--cl-primary-soft);
  border-color: var(--cl-primary);
}

.inline-link {
  color: var(--cl-primary);
  font-weight: 600;
}

.inline-link:hover {
  text-decoration: underline;
}

/* ---------------------------------- 引用 ----------------------------------- */

.citation-list {
  display: grid;
  gap: 6px;
}

.citation-details {
  padding: 8px 10px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: var(--cl-surface-subtle);
}

.citation-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  list-style: none;
}

.citation-summary::-webkit-details-marker {
  display: none;
}

.citation-summary::before {
  content: '▸';
  color: var(--cl-muted);
  font-size: 11px;
}

.citation-details[open] .citation-summary::before {
  content: '▾';
}

.citation-index {
  color: var(--cl-primary);
  font-size: 12px;
  font-weight: 700;
}

.citation-title {
  color: var(--cl-ink);
  font-size: 13px;
  font-weight: 600;
}

.citation-snippet {
  margin-top: 6px;
  color: var(--cl-text);
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.citation-ids {
  margin-top: 3px;
  font-size: 11px;
}

/* --------------------------------- 输入区 ---------------------------------- */

.composer {
  display: flex;
  align-items: flex-end;
  gap: 12px;
  padding: 12px clamp(12px, 2vw, 18px) 14px;
  border-top: 1px solid var(--cl-border);
  background: var(--cl-surface);
}

.composer-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 4px;
}

.composer-label {
  color: var(--cl-ink);
  font-size: 12px;
  font-weight: 600;
}

.composer-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 4px 10px;
  font-size: 11px;
}

.field-error {
  color: var(--cl-danger);
  font-size: 12px;
}

.composer-send {
  min-height: 44px;
  flex: 0 0 auto;
  padding: 0 22px;
}

@media (max-width: 640px) {
  .chat-shell {
    height: calc(100dvh - 230px);
    min-height: 520px;
    max-height: 720px;
  }

  .chat-toolbar {
    align-items: flex-start;
  }

  .toolbar-field {
    flex-direction: column;
    align-items: flex-start;
    width: 100%;
  }

  .course-select {
    width: 100%;
  }

  .toolbar-side {
    width: 100%;
    justify-content: space-between;
    margin-left: 0;
  }

  .bubble {
    max-width: 92%;
  }

  .composer {
    flex-direction: column;
    align-items: stretch;
  }

  .composer-send {
    width: 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .message-scroll {
    scroll-behavior: auto;
  }

  .typing-dot {
    animation: none;
  }
}
</style>
