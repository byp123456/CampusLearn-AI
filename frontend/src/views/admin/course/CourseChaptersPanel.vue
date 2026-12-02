<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { Delete, Plus, Refresh } from '@element-plus/icons-vue'

import {
  createChapter,
  deleteChapter,
  fetchManagedChapters,
  reorderChapters,
  updateChapter
} from '@/api/courseChapters'
import { ApiError, toUserMessage } from '@/api/errors'
import type { ChapterAdminVO } from '@/api/types'
import FileUpload from '@/components/FileUpload.vue'
import { confirmAction } from '@/utils/confirm'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'
import {
  canMoveChapter,
  chapterFormFromVO,
  chapterFormIssues,
  CHAPTER_FORCE_DELETE_MESSAGE,
  createEmptyChapterForm,
  isChapterForceDeleteRequired,
  moveChapterIds,
  toChapterCreateRequest,
  toChapterUpdateRequest,
  type ChapterFormState,
  type ChapterMoveDirection
} from './chapterAdminRules'

/**
 * 管理端课程编辑页「章节管理」面板（M1.8，`Implements.md` §19 D-L-12）。
 *
 * - 列表：`GET /courses/{courseId}/chapters/manage`（标题/排序/试看/视频标记，可含软删除）；
 * - 新增/编辑：标题 + 排序 + 试看开关 + 视频（先 `POST /files` bizType=COURSE_VIDEO 上传回填 URL）；
 * - 排序：上移/下移 → `PATCH .../chapters/order` 传全量 chapterIds；
 * - 删除：软删除；课程已有学习者 → 422/5001「需二次确认」→ 确认后 `force=true` 重试（保留学习进度）。
 */

const props = defineProps<{ courseId: number }>()

const chapters = ref<ChapterAdminVO[]>([])
const includeDeleted = ref(false)
const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const reordering = ref(false)
const deletingId = ref<number | null>(null)

const dialogVisible = ref(false)
const dialogMode = ref<'create' | 'edit'>('create')
const editingChapterId = ref<number | null>(null)
const form = reactive<ChapterFormState>(createEmptyChapterForm())
const formError = ref('')
const saving = ref(false)

let loadSeq = 0

const visibleChapters = computed(() =>
  [...chapters.value].sort(
    (left, right) => (left.sortOrder ?? 0) - (right.sortOrder ?? 0) || left.chapterId - right.chapterId
  )
)
const activeChapters = computed(() => visibleChapters.value.filter((chapter) => !chapter.deleted))
const dialogTitle = computed(() => (dialogMode.value === 'create' ? '新增章节' : '编辑章节'))

function videoLabel(chapter: ChapterAdminVO): string {
  if (!chapter.videoUrl) {
    return '未上传'
  }
  return '已上传'
}

async function load(): Promise<void> {
  const courseId = props.courseId
  if (!courseId || courseId <= 0) {
    return
  }
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const data = await fetchManagedChapters(courseId, includeDeleted.value)
    if (seq !== loadSeq) {
      return
    }
    chapters.value = data
  } catch (error) {
    if (seq !== loadSeq) {
      return
    }
    chapters.value = []
    loadError.value = toUserMessage(error)
    loadTraceId.value = error instanceof ApiError ? (error.traceId ?? '') : ''
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function resetForm(): void {
  Object.assign(form, createEmptyChapterForm())
  editingChapterId.value = null
  formError.value = ''
}

function openCreate(): void {
  resetForm()
  dialogMode.value = 'create'
  dialogVisible.value = true
}

function openEdit(chapter: ChapterAdminVO): void {
  Object.assign(form, chapterFormFromVO(chapter))
  editingChapterId.value = chapter.chapterId
  formError.value = ''
  dialogMode.value = 'edit'
  dialogVisible.value = true
}

async function saveChapter(): Promise<void> {
  if (saving.value) {
    return
  }
  const issues = chapterFormIssues(form)
  if (issues.length > 0) {
    formError.value = issues[0].message
    return
  }

  saving.value = true
  formError.value = ''
  try {
    if (dialogMode.value === 'create') {
      await createChapter(props.courseId, toChapterCreateRequest(form))
      notifySuccess('章节已新增')
    } else if (editingChapterId.value !== null) {
      await updateChapter(props.courseId, editingChapterId.value, toChapterUpdateRequest(form))
      notifySuccess('章节已保存')
    }
    dialogVisible.value = false
    await load()
  } catch (error) {
    formError.value = toUserMessage(error)
    notifyError(error, '章节保存失败')
  } finally {
    saving.value = false
  }
}

async function moveChapter(index: number, direction: ChapterMoveDirection): Promise<void> {
  if (reordering.value || includeDeleted.value) {
    return
  }
  const chapterIds = moveChapterIds(activeChapters.value, index, direction)
  if (!chapterIds) {
    return
  }
  reordering.value = true
  try {
    await reorderChapters(props.courseId, chapterIds)
    notifySuccess('章节顺序已更新')
    await load()
  } catch (error) {
    notifyError(error, '章节排序失败')
  } finally {
    reordering.value = false
  }
}

async function removeChapter(chapter: ChapterAdminVO): Promise<void> {
  if (deletingId.value !== null) {
    return
  }
  const outcome = await confirmAction({
    title: '删除章节',
    message: `确认删除章节「${chapter.title}」？删除为软删除，已产生的学习进度会保留。`,
    confirmText: '删除',
    danger: true
  })
  if (!outcome.confirmed) {
    return
  }

  deletingId.value = chapter.chapterId
  try {
    try {
      await deleteChapter(props.courseId, chapter.chapterId, false)
    } catch (error) {
      if (!isChapterForceDeleteRequired(error)) {
        throw error
      }
      // 422/5001：课程已有学习者，需二次确认后 force=true 重试（软删除，进度保留）。
      const forced = await confirmAction({
        title: '删除需二次确认',
        message: CHAPTER_FORCE_DELETE_MESSAGE,
        confirmText: '仍要删除',
        danger: true
      })
      if (!forced.confirmed) {
        return
      }
      await deleteChapter(props.courseId, chapter.chapterId, true)
    }
    notifySuccess('章节已删除（软删除，学习进度保留）')
    await load()
  } catch (error) {
    notifyError(error, '章节删除失败')
  } finally {
    deletingId.value = null
  }
}

function toggleDeletedView(event: Event): void {
  const checked = (event.target as HTMLInputElement | null)?.checked ?? false
  includeDeleted.value = checked
  if (checked) {
    notifyWarning('已切换为「含已删除章节」只读视图，排序与新增已禁用')
  }
  void load()
}

watch(
  () => props.courseId,
  () => {
    includeDeleted.value = false
    resetForm()
    dialogVisible.value = false
    void load()
  },
  { immediate: true }
)
</script>

<template>
  <section class="surface chapters-panel" data-test="chapters-panel">
    <header class="panel-header">
      <div>
        <h2 class="panel-title">课程章节（课时）管理</h2>
        <p class="panel-subtitle muted">
          章节即课时：可配置免费试看与课时视频（mp4/webm ≤100MB）。删除为软删除，学习进度保留；
          课程已有学习者时需二次确认。
        </p>
      </div>
      <div class="header-actions">
        <label class="deleted-toggle">
          <input
            type="checkbox"
            :checked="includeDeleted"
            data-test="chapter-deleted-toggle"
            @change="toggleDeletedView"
          />
          <span>显示已删除</span>
        </label>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新列表</el-button>
        <el-button
          type="primary"
          :icon="Plus"
          :disabled="includeDeleted"
          data-test="chapter-add"
          @click="openCreate"
        >
          新增章节
        </el-button>
      </div>
    </header>

    <div v-if="loading" class="list-state">
      <el-skeleton animated :rows="4" />
    </div>

    <el-result
      v-else-if="loadError"
      class="list-state"
      icon="warning"
      title="章节列表加载失败"
      :sub-title="loadError"
    >
      <template #extra>
        <p v-if="loadTraceId" class="trace-hint">traceId：<code>{{ loadTraceId }}</code></p>
        <el-button type="primary" @click="load">重新加载</el-button>
      </template>
    </el-result>

    <el-empty
      v-else-if="visibleChapters.length === 0"
      description="课程暂无章节，点击「新增章节」创建第一个课时"
      :image-size="72"
      data-test="chapters-empty"
    />

    <el-table v-else :data="visibleChapters" stripe class="chapter-table" data-test="chapter-table">
      <el-table-column label="#" width="64" align="center">
        <template #default="{ $index }">
          <span class="chapter-index">{{ String($index + 1).padStart(2, '0') }}</span>
        </template>
      </el-table-column>

      <el-table-column label="章节标题" min-width="220">
        <template #default="{ row }">
          <div class="chapter-cell">
            <span class="chapter-title" :class="{ 'is-deleted': row.deleted }">{{ row.title }}</span>
            <span v-if="row.deleted" class="muted chapter-meta">
              已软删除 · ID {{ row.chapterId }}
            </span>
            <span v-else class="muted chapter-meta">chapterId {{ row.chapterId }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="排序" width="80" align="right">
        <template #default="{ row }">
          <span class="sort-value">{{ row.sortOrder }}</span>
        </template>
      </el-table-column>

      <el-table-column label="试看" width="92" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.freePreview" type="warning" effect="plain" size="small">试看</el-tag>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>

      <el-table-column label="视频" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="row.videoUrl ? 'success' : 'info'" effect="plain" size="small">
            {{ videoLabel(row) }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="操作" width="280" align="center">
        <template #default="{ row, $index }">
          <div class="row-actions">
            <template v-if="!row.deleted">
              <el-button
                link
                type="primary"
                :data-test="`chapter-edit-${row.chapterId}`"
                @click="openEdit(row)"
              >
                编辑
              </el-button>
              <el-button
                link
                :disabled="reordering || includeDeleted || !canMoveChapter(activeChapters, activeChapters.indexOf(row), 'up')"
                :data-test="`chapter-move-up-${row.chapterId}`"
                @click="moveChapter($index, 'up')"
              >
                上移
              </el-button>
              <el-button
                link
                :disabled="reordering || includeDeleted || !canMoveChapter(activeChapters, activeChapters.indexOf(row), 'down')"
                :data-test="`chapter-move-down-${row.chapterId}`"
                @click="moveChapter($index, 'down')"
              >
                下移
              </el-button>
              <el-button
                link
                type="danger"
                :icon="Delete"
                :loading="deletingId === row.chapterId"
                :data-test="`chapter-delete-${row.chapterId}`"
                @click="removeChapter(row)"
              >
                删除
              </el-button>
            </template>
            <span v-else class="muted">已删除（只读）</span>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <p class="api-hint muted">
      接口：<code>GET/POST /api/v1/courses/{{ courseId }}/chapters</code> ·
      <code>PATCH .../chapters/order</code> · <code>DELETE .../chapters/{chapterId}?force=</code> ·
      视频：<code>POST /api/v1/files</code>（bizType=COURSE_VIDEO）
    </p>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      width="640px"
      data-test="chapter-dialog"
    >
      <el-form label-position="top" :model="form" @submit.prevent="saveChapter">
        <el-form-item label="章节标题（≤128）" required>
          <el-input
            v-model="form.title"
            maxlength="128"
            show-word-limit
            placeholder="如：第 1 章 环境准备"
            data-test="chapter-title-input"
          />
        </el-form-item>

        <div class="form-grid">
          <el-form-item label="排序（≥0，留空自动追加末尾）">
            <el-input
              v-model="form.sortOrder"
              inputmode="numeric"
              maxlength="4"
              placeholder="留空自动排序"
              data-test="chapter-sort-input"
            />
          </el-form-item>
          <el-form-item label="免费试看">
            <el-switch
              v-model="form.freePreview"
              active-text="允许试看"
              inactive-text="不开通不可看"
              data-test="chapter-free-preview"
            />
          </el-form-item>
        </div>

        <el-form-item label="课时视频（mp4/webm，≤100MB）">
          <FileUpload
            v-model="form.videoUrl"
            biz-type="COURSE_VIDEO"
            variant="video"
            :max-size-mb="100"
            hint="支持 mp4/webm，≤100MB；上传成功后自动回填 videoUrl"
            data-test="chapter-video-upload"
          />
          <el-input
            v-model="form.videoUrl"
            class="video-url-input"
            maxlength="1024"
            clearable
            placeholder="或直接粘贴视频地址"
            data-test="chapter-video-url"
          />
        </el-form-item>

        <p v-if="formError" class="inline-error" data-test="chapter-form-error">{{ formError }}</p>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" data-test="chapter-save" @click="saveChapter">
          保存章节
        </el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.chapters-panel {
  padding: 22px 24px;
}

.panel-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.panel-title {
  color: var(--cl-ink);
  font-size: 17px;
  font-weight: 700;
}

.panel-subtitle {
  margin-top: 4px;
  max-width: 620px;
  font-size: 12px;
  line-height: 1.7;
}

.header-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.deleted-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--cl-muted);
  font-size: 12px;
  cursor: pointer;
  user-select: none;
}

.list-state {
  padding: 8px 0;
}

.chapter-table :deep(th.el-table__cell) {
  background: #f8fafc;
  color: var(--cl-muted);
  font-weight: 600;
}

.chapter-index {
  color: var(--cl-primary);
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
}

.chapter-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.chapter-title {
  color: var(--cl-ink);
  font-weight: 600;
}

.chapter-title.is-deleted {
  color: var(--cl-muted);
  text-decoration: line-through;
}

.chapter-meta {
  font-size: 11px;
}

.sort-value {
  color: var(--cl-primary);
  font-variant-numeric: tabular-nums;
  font-weight: 600;
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 2px 6px;
}

.api-hint {
  margin-top: 10px;
  font-size: 12px;
  line-height: 1.8;
}

.api-hint code {
  padding: 1px 5px;
  border-radius: 5px;
  background: #eef2f7;
}

.form-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 0 16px;
}

.video-url-input {
  margin-top: 8px;
}

.inline-error {
  margin-top: 4px;
  color: #b91c1c;
  font-size: 12px;
}

@media (max-width: 760px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>







