<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Delete, Refresh } from '@element-plus/icons-vue'

import { addCourseDocument, deleteCourseDocument, fetchCourseDocuments } from '@/api/courseDocuments'
import { ApiError, toUserMessage } from '@/api/errors'
import type { CourseDocumentVO, FileVO } from '@/api/types'
import FileUpload from '@/components/FileUpload.vue'
import { confirmAction } from '@/utils/confirm'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import {
  canPreviewInBrowser,
  fileKind,
  fileKindLabel,
  formatFileSize
} from '@/utils/file'

/**
 * 课程预览文档管理（M1.6，管理端课程编辑页）。
 *
 * 流程：`FileUpload`（bizType=COURSE_DOC）→ `POST /files` 得到 fileId →
 * `POST /courses/{courseId}/documents` 绑定标题与排序；列表复用公开 GET。
 */

const props = defineProps<{ courseId: number }>()

const documents = ref<CourseDocumentVO[]>([])
const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')

const pendingUrl = ref('')
const pendingFileId = ref<number | undefined>(undefined)
const title = ref('')
const sortOrder = ref('0')
/** M1.8：免费试看（游客/未开通学生仅能看到试看文档） */
const freePreview = ref(false)
const adding = ref(false)
const addError = ref('')
const deletingId = ref<number | null>(null)

const canAdd = computed(
  () => Boolean(pendingFileId.value) && title.value.trim().length > 0 && !adding.value
)

function nextSortOrder(): string {
  const max = documents.value.reduce((acc, doc) => Math.max(acc, doc.sortOrder ?? 0), -1)
  return String(max + 1)
}

async function load(): Promise<void> {
  if (!props.courseId || props.courseId <= 0) {
    return
  }
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    documents.value = await fetchCourseDocuments(props.courseId)
  } catch (error) {
    documents.value = []
    const apiError = error instanceof ApiError ? error : null
    loadError.value = toUserMessage(error)
    loadTraceId.value = apiError?.traceId ?? ''
  } finally {
    loading.value = false
  }
}

function handleUploaded(file: FileVO): void {
  title.value = file.originalName.replace(/\.[^.]+$/, '') || file.originalName
  sortOrder.value = nextSortOrder()
  addError.value = ''
}

function resetPending(): void {
  pendingUrl.value = ''
  pendingFileId.value = undefined
  title.value = ''
  sortOrder.value = '0'
  freePreview.value = false
  addError.value = ''
}

function parseSortOrder(): number | null {
  const raw = sortOrder.value.trim()
  if (!raw) {
    return 0
  }
  const value = Number(raw)
  return Number.isInteger(value) && value >= 0 ? value : null
}

async function addDocument(): Promise<void> {
  if (adding.value) {
    return
  }
  if (!pendingFileId.value) {
    notifyWarning('请先上传课程文档文件')
    return
  }
  const trimmedTitle = title.value.trim()
  if (!trimmedTitle) {
    notifyWarning('请填写文档标题')
    return
  }
  if (trimmedTitle.length > 128) {
    notifyWarning('文档标题不能超过 128 个字符')
    return
  }
  const order = parseSortOrder()
  if (order === null) {
    notifyWarning('排序需为 ≥0 的整数')
    return
  }

  adding.value = true
  addError.value = ''
  try {
    await addCourseDocument(props.courseId, {
      fileId: pendingFileId.value,
      title: trimmedTitle,
      sortOrder: order,
      freePreview: freePreview.value
    })
    notifySuccess('课程文档已添加')
    resetPending()
    await load()
  } catch (error) {
    addError.value = toUserMessage(error)
    notifyError(error, '课程文档添加失败')
  } finally {
    adding.value = false
  }
}

async function removeDocument(document: CourseDocumentVO): Promise<void> {
  if (deletingId.value !== null) {
    return
  }
  const outcome = await confirmAction({
    title: '删除课程文档',
    message: `确认删除文档「${document.title}」？删除后学生将无法再预览该文件。`,
    confirmText: '删除',
    danger: true
  })
  if (!outcome.confirmed) {
    return
  }

  deletingId.value = document.documentId
  try {
    await deleteCourseDocument(props.courseId, document.documentId)
    notifySuccess('课程文档已删除')
    await load()
  } catch (error) {
    notifyError(error, '课程文档删除失败')
  } finally {
    deletingId.value = null
  }
}

function kindLabel(document: CourseDocumentVO): string {
  return fileKindLabel(fileKind(document.contentType, document.url))
}

function previewable(document: CourseDocumentVO): boolean {
  return canPreviewInBrowser(fileKind(document.contentType, document.url))
}

watch(
  () => props.courseId,
  () => {
    resetPending()
    void load()
  },
  { immediate: true }
)
</script>

<template>
  <section class="surface documents-panel">
    <header class="panel-header">
      <div>
        <h2 class="panel-title">课程预览文档</h2>
        <p class="panel-subtitle muted">
          先上传文件（bizType=COURSE_DOC），再绑定标题与排序；学生可在课程详情页打开预览。
        </p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新列表</el-button>
    </header>

    <div class="add-panel">
      <FileUpload
        v-model="pendingUrl"
        v-model:file-id="pendingFileId"
        biz-type="COURSE_DOC"
        variant="document"
        :max-size-mb="20"
        hint="支持 pdf/md/docx/pptx/txt，≤20MB；上传成功后填写标题再添加"
        @uploaded="handleUploaded"
      />

      <div class="meta-grid">
        <label class="field">
          <span class="field-label">文档标题</span>
          <el-input
            v-model="title"
            maxlength="128"
            show-word-limit
            placeholder="如：课程大纲 / 第一章讲义"
            data-test="document-title"
          />
        </label>
        <label class="field field-order">
          <span class="field-label">排序（≥0）</span>
          <el-input v-model="sortOrder" inputmode="numeric" maxlength="6" data-test="document-sort" />
        </label>
        <label class="field field-preview">
          <span class="field-label">免费试看</span>
          <el-switch
            v-model="freePreview"
            active-text="试看"
            inactive-text="仅学习者"
            data-test="document-free-preview"
          />
        </label>
        <el-button
          class="add-button"
          type="primary"
          :disabled="!canAdd"
          :loading="adding"
          data-test="document-add"
          @click="addDocument"
        >
          添加文档
        </el-button>
      </div>

      <p class="api-hint muted">
        接口：<code>POST /api/v1/files</code> → <code>POST /api/v1/courses/{{ courseId }}/documents</code>
        （body 含 <code>freePreview</code>：试看文档对游客开放，其余文档仅已开通学习者可见）
      </p>
      <p v-if="addError" class="inline-error">{{ addError }}</p>
    </div>

    <div v-if="loading" class="list-state">
      <el-skeleton animated :rows="3" />
    </div>

    <el-result
      v-else-if="loadError"
      class="list-state"
      icon="warning"
      title="文档列表加载失败"
      :sub-title="loadError"
    >
      <template #extra>
        <p v-if="loadTraceId" class="trace-hint">traceId：<code>{{ loadTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty v-else-if="documents.length === 0" description="尚未添加课程预览文档" :image-size="72" />

    <ul v-else class="document-list">
      <li v-for="document in documents" :key="document.documentId" class="document-item">
        <span class="doc-order">{{ document.sortOrder }}</span>
        <div class="doc-main">
          <span class="doc-title">{{ document.title }}</span>
          <span class="doc-meta muted">
            {{ kindLabel(document) }} · {{ formatFileSize(document.sizeBytes) }} · documentId
            {{ document.documentId }}
          </span>
        </div>
        <el-tag size="small" effect="plain" :type="previewable(document) ? 'success' : 'info'">
          {{ previewable(document) ? '可预览' : '需下载' }}
        </el-tag>
        <el-tag
          size="small"
          effect="plain"
          :type="document.freePreview ? 'warning' : 'info'"
          :data-test="`document-preview-tag-${document.documentId}`"
        >
          {{ document.freePreview ? '试看' : '仅学习者' }}
        </el-tag>
        <a
          class="doc-open"
          :href="document.url"
          target="_blank"
          rel="noopener noreferrer"
          :aria-label="`打开文档：${document.title}`"
        >
          打开
        </a>
        <el-button
          link
          type="danger"
          :icon="Delete"
          :loading="deletingId === document.documentId"
          @click="removeDocument(document)"
        >
          删除
        </el-button>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.documents-panel {
  padding: 22px 24px;
}

.panel-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.panel-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.panel-subtitle {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.7;
}

.add-panel {
  padding: 16px;
  border: 1px solid var(--cl-border);
  border-radius: 12px;
  background: #f8fafc;
}

.meta-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 120px 170px auto;
  gap: 12px;
  align-items: end;
  margin-top: 14px;
}

.field-preview :deep(.el-switch) {
  height: 32px;
}

.field {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 6px;
}

.field-label {
  color: var(--cl-muted);
  font-size: 12px;
}

.add-button {
  height: 32px;
}

.api-hint {
  margin-top: 10px;
  font-size: 12px;
}

.api-hint code {
  padding: 1px 5px;
  border-radius: 5px;
  background: #eef2f7;
}

.inline-error {
  margin-top: 8px;
  color: #b91c1c;
  font-size: 12px;
}

.list-state {
  padding: 12px 0;
}

.document-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 16px;
}

.document-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding: 11px 14px;
  border: 1px solid var(--cl-border);
  border-radius: 10px;
  background: #fff;
}

.doc-order {
  display: grid;
  width: 26px;
  height: 26px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: 8px;
  background: var(--cl-primary-soft);
  color: var(--cl-primary);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
}

.doc-main {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 2px;
}

.doc-title {
  overflow: hidden;
  color: var(--cl-ink);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.doc-meta {
  font-size: 11px;
}

.doc-open {
  color: var(--cl-primary);
  font-size: 13px;
  font-weight: 600;
}

.doc-open:hover {
  text-decoration: underline;
}

@media (max-width: 760px) {
  .meta-grid {
    grid-template-columns: 1fr;
  }

  .add-button {
    justify-self: flex-start;
  }
}
</style>
