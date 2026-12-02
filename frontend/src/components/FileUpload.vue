<script setup lang="ts">
import { computed, ref } from 'vue'
import { Delete, Document, RefreshRight, Upload } from '@element-plus/icons-vue'
import type { UploadRawFile, UploadRequestOptions } from 'element-plus'

import { uploadFile } from '@/api/file'
import type { FileBizType, FileVO } from '@/api/types'
import {
  acceptForBizType,
  allowedExtensionsForBizType,
  canPreviewInBrowser,
  fileKind,
  fileKindLabel,
  fileNameFromUrl,
  formatFileSize,
  maxSizeMBForBizType,
  uploadErrorMessage,
  validateUploadFile
} from '@/utils/file'
import { notifyError, notifySuccess, notifyWarning } from '@/utils/feedback'

/**
 * 通用文件上传组件（M1.6 `POST /api/v1/files`；M1.8 扩展课程视频）。
 *
 * - 头像/课程封面/课程文档/课程视频共用，按 `bizType` 决定白名单与大小上限
 *   （图片 5MB、文档 20MB、视频 100MB）；
 * - 通过 `el-upload` 的 `http-request` 走统一 axios 封装（自动带 token、统一错误码）；
 * - 状态：uploading（进度）/ success（预览 + 打开）/ error（文案 + 重试）；
 * - `v-model` 绑定 URL，`v-model:file-id` 绑定服务端 fileId（课程文档需要）。
 */

type UploadVariant = 'avatar' | 'image' | 'document' | 'video'

const props = defineProps<{
  bizType: FileBizType
  /** 已上传文件 URL（v-model） */
  modelValue?: string
  /** 服务端 fileId（v-model:file-id） */
  fileId?: number
  /** 覆盖业务默认白名单（扩展名，如 `.png,.jpg`） */
  accept?: string
  /** 覆盖业务默认大小上限（MB） */
  maxSizeMB?: number
  /** 展示形态：头像 / 图片封面 / 文档 */
  variant?: UploadVariant
  /** 补充说明文案 */
  hint?: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: string]
  'update:fileId': [value: number | undefined]
  uploaded: [file: FileVO]
  cleared: []
}>()

const uploading = ref(false)
const progress = ref(0)
const errorText = ref('')
const lastFile = ref<File | null>(null)
const uploadedMeta = ref<{ name: string; size: number } | null>(null)

const variant = computed<UploadVariant>(() => props.variant ?? 'document')
const currentUrl = computed(() => props.modelValue ?? '')
const hasValue = computed(() => Boolean(currentUrl.value))
const limitMB = computed(() => props.maxSizeMB ?? maxSizeMBForBizType(props.bizType))
const resolvedAccept = computed(() => props.accept || acceptForBizType(props.bizType))
const displayName = computed(
  () => uploadedMeta.value?.name || fileNameFromUrl(currentUrl.value) || '文件'
)
const displaySize = computed(() => (uploadedMeta.value ? formatFileSize(uploadedMeta.value.size) : ''))
const kind = computed(() => fileKind(null, currentUrl.value || displayName.value))
const kindLabel = computed(() => fileKindLabel(kind.value))
const previewable = computed(() => canPreviewInBrowser(kind.value))
const canRetry = computed(() => Boolean(errorText.value) && Boolean(lastFile.value) && !uploading.value)
const fallbackInitial = computed(() => displayName.value.trim().slice(0, 1).toUpperCase() || 'F')
const uploadLabel = computed(() => {
  if (hasValue.value) {
    return '重新上传'
  }
  if (variant.value === 'avatar') {
    return '上传头像'
  }
  if (variant.value === 'image') {
    return '上传封面'
  }
  return variant.value === 'video' ? '上传视频' : '选择文件'
})
const defaultHint = computed(() => {
  if (variant.value === 'avatar') {
    return `支持 ${allowedExtensionsForBizType(props.bizType).join('/')}，单个文件 ≤${limitMB.value}MB`
  }
  const typeText =
    variant.value === 'image'
      ? 'jpg/jpeg/png/webp/gif'
      : allowedExtensionsForBizType(props.bizType).join('/')
  return `支持 ${typeText}，单个文件 ≤${limitMB.value}MB`
})
const helperText = computed(() => props.hint || defaultHint.value)

function validationOptions(): { bizType: FileBizType; maxSizeMB: number } {
  return { bizType: props.bizType, maxSizeMB: limitMB.value }
}

/** 本地校验并上传（供 `before-upload` 与单元测试复用）。 */
async function handleFile(file: File): Promise<void> {
  errorText.value = ''
  const issue = validateUploadFile(file, validationOptions())
  if (issue) {
    lastFile.value = file
    errorText.value = issue
    notifyWarning(issue)
    return
  }
  lastFile.value = file
  await performUpload(file)
}

/** 实际发起请求：成功回填 URL/fileId，失败保留文件用于重试。 */
async function performUpload(file: File): Promise<void> {
  uploading.value = true
  progress.value = 0
  errorText.value = ''
  try {
    const result = await uploadFile(file, props.bizType, {
      onProgress: (percent) => {
        progress.value = percent
      }
    })
    uploadedMeta.value = { name: result.originalName, size: result.sizeBytes }
    progress.value = 100
    emit('update:modelValue', result.url)
    emit('update:fileId', result.fileId)
    emit('uploaded', result)
    notifySuccess(`「${result.originalName}」上传成功`)
  } catch (error) {
    errorText.value = uploadErrorMessage(error)
    notifyError(error, '文件上传失败，请重试')
  } finally {
    uploading.value = false
  }
}

/** el-upload 的 http-request：拦截默认 XHR，复用统一 axios 封装。 */
function handleHttpRequest(options: UploadRequestOptions): Promise<void> {
  return performUpload(options.file)
}

/** el-upload 的 before-upload：不通过时阻止请求并展示本地校验文案。 */
function beforeUpload(rawFile: UploadRawFile): boolean {
  const issue = validateUploadFile(rawFile, validationOptions())
  if (issue) {
    lastFile.value = rawFile
    errorText.value = issue
    notifyWarning(issue)
    return false
  }
  lastFile.value = rawFile
  errorText.value = ''
  return true
}

async function retry(): Promise<void> {
  if (!lastFile.value || uploading.value) {
    return
  }
  // 重试仍先走本地校验：文件过大/类型不支持不会因「重试」绕过前端拦截。
  await handleFile(lastFile.value)
}

function clear(): void {
  if (uploading.value) {
    return
  }
  uploadedMeta.value = null
  lastFile.value = null
  errorText.value = ''
  progress.value = 0
  emit('update:modelValue', '')
  emit('update:fileId', undefined)
  emit('cleared')
}

defineExpose({ handleFile, retry, clear })
</script>

<template>
  <div class="file-upload" :class="`is-${variant}`" :data-biz-type="bizType">
    <!-- 头像：圆形预览 + 按钮 -->
    <div v-if="variant === 'avatar'" class="avatar-block">
      <el-avatar :size="88" :src="currentUrl || undefined" class="avatar-preview">
        {{ fallbackInitial }}
      </el-avatar>
      <div class="avatar-copy">
        <div class="action-row">
          <el-upload
            :show-file-list="false"
            :auto-upload="true"
            :accept="resolvedAccept"
            :disabled="uploading"
            :http-request="handleHttpRequest"
            :before-upload="beforeUpload"
          >
            <el-button :icon="Upload" :loading="uploading">{{ uploadLabel }}</el-button>
          </el-upload>
          <el-button v-if="hasValue" link type="danger" :icon="Delete" @click="clear">移除</el-button>
        </div>
        <p class="hint muted">{{ helperText }}</p>
        <p v-if="hasValue" class="current muted">当前：{{ displayName }}<template v-if="displaySize"> · {{ displaySize }}</template></p>
      </div>
    </div>

    <!-- 图片封面：宽幅预览 -->
    <div v-else-if="variant === 'image'" class="image-block">
      <div class="image-preview">
        <img v-if="hasValue" :src="currentUrl" :alt="`已上传图片：${displayName}`" />
        <span v-else class="image-fallback">
          <el-icon><Document /></el-icon>
          未上传
        </span>
      </div>
      <div class="image-copy">
        <div class="action-row">
          <el-upload
            :show-file-list="false"
            :auto-upload="true"
            :accept="resolvedAccept"
            :disabled="uploading"
            :http-request="handleHttpRequest"
            :before-upload="beforeUpload"
          >
            <el-button :icon="Upload" :loading="uploading">{{ uploadLabel }}</el-button>
          </el-upload>
          <el-button v-if="hasValue" link type="danger" :icon="Delete" @click="clear">移除</el-button>
        </div>
        <p class="hint muted">{{ helperText }}</p>
        <p v-if="hasValue" class="current muted">当前：{{ displayName }}<template v-if="displaySize"> · {{ displaySize }}</template></p>
      </div>
    </div>

    <!-- 视频（M1.8 课程视频）：宽幅播放器预览 -->
    <div v-else-if="variant === 'video'" class="image-block video-block">
      <div class="image-preview video-preview">
        <video
          v-if="hasValue"
          :src="currentUrl"
          class="video-preview-player"
          controls
          preload="metadata"
          data-test="uploaded-video"
        />
        <span v-else class="image-fallback">
          <el-icon><Document /></el-icon>
          未上传视频
        </span>
      </div>
      <div class="image-copy">
        <div class="action-row">
          <el-upload
            :show-file-list="false"
            :auto-upload="true"
            :accept="resolvedAccept"
            :disabled="uploading"
            :http-request="handleHttpRequest"
            :before-upload="beforeUpload"
          >
            <el-button :icon="Upload" :loading="uploading">{{ uploadLabel }}</el-button>
          </el-upload>
          <el-button v-if="hasValue" link type="danger" :icon="Delete" @click="clear">移除</el-button>
        </div>
        <p class="hint muted">{{ helperText }}</p>
        <p v-if="hasValue" class="current muted">当前：{{ displayName }}<template v-if="displaySize"> · {{ displaySize }}</template></p>
      </div>
    </div>

    <!-- 文档：文件行 + 打开/预览提示 -->
    <div v-else class="document-block">
      <div class="document-row" :class="{ 'is-filled': hasValue }">
        <el-icon class="doc-icon"><Document /></el-icon>
        <div class="doc-copy">
          <span class="doc-name">{{ hasValue ? displayName : '尚未选择文件' }}</span>
          <span class="doc-meta muted">
            {{ hasValue ? [kindLabel, displaySize].filter(Boolean).join(' · ') : helperText }}
          </span>
        </div>
        <div class="doc-actions">
          <el-upload
            :show-file-list="false"
            :auto-upload="true"
            :accept="resolvedAccept"
            :disabled="uploading"
            :http-request="handleHttpRequest"
            :before-upload="beforeUpload"
          >
            <el-button :icon="Upload" :loading="uploading">{{ uploadLabel }}</el-button>
          </el-upload>
          <el-button v-if="hasValue" link type="danger" :icon="Delete" @click="clear">移除</el-button>
        </div>
      </div>
      <p v-if="hasValue" class="doc-link">
        <a :href="currentUrl" target="_blank" rel="noopener noreferrer">打开已上传文件</a>
        <span class="muted">{{ previewable ? '可在浏览器直接预览' : '需下载后查看' }}</span>
      </p>
    </div>

    <div v-if="uploading" class="upload-progress" role="status" aria-live="polite">
      <div class="upload-progress-bar"><span :style="{ width: `${progress}%` }" /></div>
      <span class="muted">上传中 {{ progress }}%</span>
    </div>

    <div v-if="errorText" class="upload-error" role="alert">
      <span>{{ errorText }}</span>
      <el-button v-if="canRetry" link type="primary" :icon="RefreshRight" @click="retry">重试</el-button>
    </div>
  </div>
</template>

<style scoped>
.file-upload {
  width: 100%;
}

.action-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.hint {
  margin-top: 6px;
  font-size: 12px;
}

.current {
  margin-top: 2px;
  font-size: 12px;
  word-break: break-all;
}

.avatar-block {
  display: flex;
  align-items: center;
  gap: 18px;
}

.avatar-preview {
  flex: 0 0 auto;
  background: linear-gradient(135deg, var(--cl-primary), var(--cl-accent));
  color: #fff;
  font-size: 26px;
  font-weight: 700;
}

.avatar-copy {
  min-width: 0;
}

.image-block {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 16px;
  align-items: center;
}

.image-preview {
  display: grid;
  height: 135px;
  place-items: center;
  overflow: hidden;
  border: 1px dashed var(--cl-border);
  border-radius: 12px;
  background: #f8fafc;
}

.image-preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.video-preview {
  background: #0f172a;
}

.video-preview-player {
  width: 100%;
  height: 100%;
  max-height: 135px;
  background: #0f172a;
}

.image-fallback {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--cl-muted);
  font-size: 12px;
}

.document-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border: 1px dashed var(--cl-border);
  border-radius: 12px;
  background: #fbfdff;
}

.document-row.is-filled {
  border-style: solid;
  border-color: #bfdbfe;
  background: var(--cl-primary-soft);
}

.doc-icon {
  flex: 0 0 auto;
  color: var(--cl-primary);
  font-size: 22px;
}

.doc-copy {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 2px;
}

.doc-name {
  overflow: hidden;
  color: var(--cl-ink);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.doc-meta {
  font-size: 12px;
}

.doc-actions {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 6px;
}

.doc-link {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  font-size: 12px;
}

.doc-link a {
  color: var(--cl-primary);
  font-weight: 600;
}

.upload-progress {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
  font-size: 12px;
}

.upload-progress-bar {
  width: 180px;
  height: 6px;
  overflow: hidden;
  border-radius: 999px;
  background: #e2e8f0;
}

.upload-progress-bar span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, var(--cl-primary), var(--cl-accent));
  transition: width 0.15s ease;
}

.upload-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
  padding: 8px 12px;
  border: 1px solid #fecaca;
  border-radius: 8px;
  background: #fef2f2;
  color: #b91c1c;
  font-size: 12px;
}

@media (max-width: 760px) {
  .image-block {
    grid-template-columns: 1fr;
  }

  .image-preview {
    height: 150px;
  }

  .document-row {
    flex-wrap: wrap;
  }
}
</style>
