<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Check, RefreshLeft } from '@element-plus/icons-vue'
import type { FormInstance } from 'element-plus'

import { changeCourseStatus, createCourse, fetchCourseDetail, forceOffShelfCourse, updateCourse } from '@/api/course'
import { ApiError } from '@/api/errors'
import type { CourseDetail, CourseStatus } from '@/api/types'
import FileUpload from '@/components/FileUpload.vue'
import { COURSE_STATUS_META } from '@/config/courseOptions'
import { useAuthStore } from '@/stores/auth'
import { confirmAction } from '@/utils/confirm'
import { notifyError, notifyInfo, notifySuccess, notifyWarning } from '@/utils/feedback'
import { formatPrice, yuanToCent } from '@/utils/money'
import CourseDocumentsPanel from './CourseDocumentsPanel.vue'
import CourseChaptersPanel from './CourseChaptersPanel.vue'
import CourseSalesCard from './CourseSalesCard.vue'
import {
  COURSE_FORM_RULES,
  COURSE_TAG_MAX_COUNT,
  courseFormFromDetail,
  courseFormIssues,
  COURSE_DIFFICULTY_OPTIONS,
  courseFormVersion,
  courseStatusActions,
  courseStatusConfirmSpec,
  createEmptyCourseForm,
  toCreateCoursePayload,
  toUpdateCoursePayload,
  buildCourseStatusRequest,
  type CourseFormState,
  type CourseStatusAction
} from './courseFormRules'

/**
 * F8 管理端课程新建/编辑（`/admin/courses/new`、`/admin/courses/:id/edit`）。
 *
 * - 表单规则镜像后端 §4.3/§4.4；
 * - 编辑携带乐观锁 `version`，冲突（5001）提示重新加载；
 * - 上下架/强制下架二次确认后复用 `PATCH` 状态接口（ADMIN 走管理端强制下架）。
 */

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const form = reactive<CourseFormState>(createEmptyCourseForm())
const currentCourse = ref<CourseDetail | null>(null)
const version = ref(0)
const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const submitting = ref(false)
const statusBusy = ref(false)
const conflict = ref(false)

const isEdit = computed(() => route.name === 'admin-course-edit')
const courseId = computed(() => {
  const raw = Array.isArray(route.params.id) ? route.params.id[0] : route.params.id
  return Number(raw)
})

const pricePreview = computed(() => {
  const cent = yuanToCent(form.priceYuan)
  return cent === null ? '—' : formatPrice(cent)
})
const statusMeta = computed(() =>
  currentCourse.value ? COURSE_STATUS_META[currentCourse.value.status] : null
)
const availableStatusActions = computed<CourseStatusAction[]>(() =>
  currentCourse.value ? courseStatusActions(currentCourse.value.status, auth.role) : []
)

function statusLabel(status: string): string {
  return COURSE_STATUS_META[status as CourseStatus]?.label ?? status
}

async function loadDetail(): Promise<void> {
  if (!isEdit.value) {
    currentCourse.value = null
    return
  }
  const id = courseId.value
  if (!Number.isInteger(id) || id <= 0) {
    loadError.value = '课程 ID 无效'
    return
  }

  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  conflict.value = false
  try {
    const detail = await fetchCourseDetail(id)
    currentCourse.value = detail
    Object.assign(form, courseFormFromDetail(detail))
    version.value = courseFormVersion(detail)
  } catch (error) {
    currentCourse.value = null
    const apiError = error instanceof ApiError ? error : null
    if (apiError?.code === 2002) {
      loadError.value = '无权编辑该课程（2002）：教师只能管理本人课程。'
    } else if (apiError?.code === 3001) {
      loadError.value = '课程不存在（3001），可能已被删除。'
    } else if (apiError?.code === 3002) {
      loadError.value = '课程未上架且非本人课程（3002），无法编辑。'
    } else {
      loadError.value = apiError?.message ?? '课程加载失败'
    }
    loadTraceId.value = apiError?.traceId ?? ''
  } finally {
    loading.value = false
  }
}

function resetForm(): void {
  Object.assign(form, currentCourse.value ? courseFormFromDetail(currentCourse.value) : createEmptyCourseForm())
  formRef.value?.clearValidate()
  notifyInfo('表单已重置')
}

async function save(): Promise<void> {
  const issues = courseFormIssues(form)
  if (issues.length > 0) {
    notifyWarning(issues[0].message)
    return
  }
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }

  submitting.value = true
  conflict.value = false
  try {
    if (isEdit.value) {
      const updated = await updateCourse(courseId.value, toUpdateCoursePayload(form, version.value))
      currentCourse.value = updated
      // 后端 CourseDetailVO 未返回 version：按乐观锁语义（每次成功更新 +1）本地推进，
      // 若期间他人修改，服务端会返回 5001 并要求刷新。
      version.value += 1
      notifySuccess('课程已保存')
    } else {
      const created = await createCourse(toCreateCoursePayload(form))
      notifySuccess('课程已创建，可继续编辑或上架')
      await router.replace({ name: 'admin-course-edit', params: { id: created.courseId } })
    }
  } catch (error) {
    if (error instanceof ApiError && error.code === 5001) {
      conflict.value = true
      notifyWarning('课程已被修改（5001），请重新加载后再保存')
    } else {
      notifyError(error)
    }
  } finally {
    submitting.value = false
  }
}

async function runStatusAction(action: CourseStatusAction): Promise<void> {
  if (!currentCourse.value) {
    return
  }
  const outcome = await confirmAction({
    ...courseStatusConfirmSpec(action, {
      courseId: currentCourse.value.courseId,
      title: currentCourse.value.title
    }),
    reasonPlaceholder: action.requireReason ? '请填写原因（≤200 字，写入审计）' : undefined
  })
  if (!outcome.confirmed) {
    return
  }

  statusBusy.value = true
  try {
    const payload = buildCourseStatusRequest(action, outcome.reason)
    const updated =
      action.endpoint === 'admin'
        ? await forceOffShelfCourse(currentCourse.value.courseId, payload)
        : await changeCourseStatus(currentCourse.value.courseId, payload)
    currentCourse.value = updated
    version.value += 1
    notifySuccess(action.target === 'ON_SHELF' ? '课程已上架' : '课程已下架')
  } catch (error) {
    notifyError(error)
  } finally {
    statusBusy.value = false
  }
}

function goList(): void {
  void router.push({ name: 'admin-courses' })
}

watch(
  () => [route.name, route.params.id],
  () => {
    if (isEdit.value) {
      void loadDetail()
    } else {
      Object.assign(form, createEmptyCourseForm())
      currentCourse.value = null
      version.value = 0
      loadError.value = ''
      conflict.value = false
      formRef.value?.clearValidate()
    }
  },
  { immediate: true }
)
</script>

<template>
  <div class="page admin-course-form">
    <el-breadcrumb separator="/" class="crumbs">
      <el-breadcrumb-item :to="{ name: 'admin-courses' }">课程管理</el-breadcrumb-item>
      <el-breadcrumb-item>{{ isEdit ? '编辑课程' : '新建课程' }}</el-breadcrumb-item>
    </el-breadcrumb>

    <div class="page-header">
      <div>
        <h1 class="page-title">{{ isEdit ? '编辑课程' : '新建课程' }}</h1>
        <p class="page-subtitle">
          {{ isEdit ? `课程 ID ${courseId} · 乐观锁 version ${version}` : '创建后可直接编辑；默认保存为草稿，也可选择直接上架。' }}
        </p>
      </div>
      <div class="header-actions">
        <el-tag v-if="statusMeta" :type="statusMeta.tagType" effect="plain">{{ statusMeta.label }}</el-tag>
        <el-button :icon="ArrowLeft" @click="goList">返回列表</el-button>
        <el-button type="primary" :icon="Check" :loading="submitting" @click="save">
          {{ isEdit ? '保存修改' : '创建课程' }}
        </el-button>
      </div>
    </div>

    <div v-if="loading" class="state-panel surface">
      <el-skeleton animated :rows="10" />
    </div>

    <el-result
      v-else-if="loadError"
      class="state-panel surface"
      icon="warning"
      title="无法打开课程"
      :sub-title="loadError"
    >
      <template #extra>
        <p v-if="loadTraceId" class="trace-hint">traceId：<code>{{ loadTraceId }}</code></p>
        <el-button type="primary" @click="goList">返回课程管理</el-button>
      </template>
    </el-result>

    <template v-else>
      <el-alert
        v-if="conflict"
        class="conflict-alert"
        type="warning"
        :closable="false"
        show-icon
        title="课程已被他人修改（5001 乐观锁冲突）"
        description="请重新加载最新数据后再保存，避免覆盖他人的修改。"
      >
        <el-button size="small" type="primary" plain :icon="RefreshLeft" @click="loadDetail">
          重新加载
        </el-button>
      </el-alert>

      <template v-if="isEdit && currentCourse">
        <section class="surface status-panel">
          <div class="status-copy">
            <h2 class="panel-title">课程状态</h2>
            <p class="muted">
              当前状态「{{ statusLabel(currentCourse.status) }}」。
              状态机：DRAFT → ON_SHELF ↔ OFF_SHELF；下架/强制下架需二次确认并写入审计。
            </p>
          </div>
          <div class="status-actions">
            <el-button
              v-for="action in availableStatusActions"
              :key="action.key"
              :type="action.danger ? 'danger' : 'success'"
              :loading="statusBusy"
              plain
              @click="runStatusAction(action)"
            >
              {{ action.label }}
            </el-button>
            <span v-if="availableStatusActions.length === 0" class="muted">当前状态无可用操作</span>
          </div>
        </section>

        <CourseSalesCard :course-id="courseId" :course-title="currentCourse.title" />
      </template>

      <el-form
        ref="formRef"
        class="surface form-panel"
        :model="form"
        :rules="COURSE_FORM_RULES"
        label-width="96px"
        label-position="top"
        @submit.prevent="save"
      >
        <div class="form-grid">
          <el-form-item class="span-2" label="课程标题" prop="title">
            <el-input v-model="form.title" maxlength="128" show-word-limit placeholder="2–128 个字符" />
          </el-form-item>

          <el-form-item label="课程分类" prop="category">
            <el-input v-model="form.category" maxlength="32" placeholder="如：编程开发" />
          </el-form-item>

          <el-form-item label="适用专业" prop="major">
            <el-input v-model="form.major" maxlength="64" placeholder="如：计算机科学与技术（选填）" />
          </el-form-item>

          <el-form-item label="难度" prop="difficulty">
            <el-select v-model="form.difficulty" placeholder="请选择难度" class="full-width">
              <el-option
                v-for="item in COURSE_DIFFICULTY_OPTIONS"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="价格（元）" prop="priceYuan">
            <el-input v-model="form.priceYuan" inputmode="decimal" placeholder="如 99.00，最多两位小数">
              <template #append>元</template>
            </el-input>
            <p class="field-hint muted">将按整数「分」提交：{{ pricePreview }}（上限 ¥100,000.00）</p>
          </el-form-item>

          <el-form-item class="span-2" label="课程封面" prop="coverUrl">
            <FileUpload
              v-model="form.coverUrl"
              biz-type="COURSE_COVER"
              variant="image"
              :max-size-mb="5"
              hint="支持 jpg/jpeg/png/webp/gif，≤5MB；上传成功后自动填入封面 URL"
            />
            <el-input
              v-model="form.coverUrl"
              class="cover-url-input"
              maxlength="512"
              placeholder="也可直接粘贴封面 URL（https://... 或 /assets/...）"
            />
            <p class="field-hint muted">保存课程时以该 URL 提交 `coverUrl`；学生端课程卡片/详情直接展示。</p>
          </el-form-item>

          <el-form-item class="span-2" label="标签" prop="tags">
            <el-select
              v-model="form.tags"
              class="full-width"
              multiple
              filterable
              allow-create
              default-first-option
              :multiple-limit="COURSE_TAG_MAX_COUNT"
              placeholder="输入后回车创建，最多 10 个，每个 ≤16 字"
            />
          </el-form-item>

          <el-form-item class="span-2" label="课程简介" prop="description">
            <el-input
              v-model="form.description"
              type="textarea"
              :rows="4"
              maxlength="2000"
              show-word-limit
              placeholder="课程目标、适合人群、章节安排（≤2000 字）"
            />
          </el-form-item>

          <el-form-item v-if="!isEdit" class="span-2" label="创建后状态">
            <el-radio-group v-model="form.status">
              <el-radio value="DRAFT">保存为草稿（推荐）</el-radio>
              <el-radio value="ON_SHELF">直接上架</el-radio>
            </el-radio-group>
          </el-form-item>
        </div>

        <div class="form-actions">
          <el-button type="primary" :icon="Check" :loading="submitting" @click="save">
            {{ isEdit ? '保存修改' : '创建课程' }}
          </el-button>
          <el-button @click="resetForm">重置</el-button>
          <el-button text @click="goList">取消并返回</el-button>
          <span class="muted form-note">
            规则镜像后端 §4.3/§4.4：标题 2–128、分类 ≤32、简介 ≤2000、封面 ≤512、标签 ≤10 个。
          </span>
        </div>
      </el-form>

      <CourseChaptersPanel
        v-if="isEdit && currentCourse && courseId > 0"
        :course-id="courseId"
      />

      <CourseDocumentsPanel
        v-if="isEdit && currentCourse && courseId > 0"
        :course-id="courseId"
      />
    </template>
  </div>
</template>

<style scoped>
.admin-course-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.crumbs {
  padding: 0 2px;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.state-panel {
  padding: 24px;
}

.conflict-alert {
  align-items: center;
}

.status-panel {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 18px 22px;
}

.status-copy {
  min-width: 260px;
  flex: 1;
}

.status-copy .muted {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.7;
}

.status-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.panel-title {
  margin-bottom: 4px;
  color: var(--cl-ink);
  font-size: 16px;
  font-weight: 700;
}

.form-panel {
  padding: 22px 24px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}

.span-2 {
  grid-column: 1 / -1;
}

.full-width {
  width: 100%;
}

.field-hint {
  margin-top: 4px;
  font-size: 12px;
}

.cover-url-input {
  margin-top: 8px;
}

.form-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 6px;
  padding-top: 16px;
  border-top: 1px dashed var(--cl-border);
}

.form-note {
  font-size: 12px;
}

@media (max-width: 860px) {
  .form-grid {
    grid-template-columns: 1fr;
  }

  .span-2 {
    grid-column: auto;
  }
}
</style>
