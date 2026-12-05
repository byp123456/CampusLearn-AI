<script setup lang="ts">
import { computed } from 'vue'

import type { CourseSummary } from '@/api/types'
import { COURSE_STATUS_META, DIFFICULTY_LABELS } from '@/config/courseOptions'
import { formatPrice } from '@/utils/money'

const props = defineProps<{ course: CourseSummary }>()

const coverInitial = computed(() => props.course.title.trim().slice(0, 1).toUpperCase() || 'C')
const tags = computed(() => (props.course.tags ?? []).filter((tag) => tag.trim()).slice(0, 3))
const teacherName = computed(() => props.course.teacherName || '讲师待定')
// 契约枚举之外的脏数据不能导致渲染崩溃（后端为准，前端只做兜底展示）。
const statusMeta = computed(() => COURSE_STATUS_META[props.course.status] ?? COURSE_STATUS_META.DRAFT)
const difficultyLabel = computed(
  () => DIFFICULTY_LABELS[props.course.difficulty] ?? props.course.difficulty
)
const studentsText = computed(() =>
  props.course.studentCount > 0 ? `${props.course.studentCount} 人在学` : '新课上架'
)
const detailTarget = computed(() => ({ name: 'course-detail', params: { id: props.course.courseId } }))
</script>

<template>
  <router-link
    class="course-card"
    :to="detailTarget"
    :aria-label="`查看课程：${course.title}`"
    data-test="course-card"
  >
    <div class="course-cover">
      <img
        v-if="course.coverUrl"
        :src="course.coverUrl"
        :alt="course.title"
        loading="lazy"
        decoding="async"
      />
      <span v-else class="cover-fallback" aria-hidden="true">{{ coverInitial }}</span>
      <el-tag class="status-tag" :type="statusMeta.tagType" size="small" effect="dark">
        {{ statusMeta.label }}
      </el-tag>
    </div>

    <div class="course-body">
      <div class="course-meta">
        <span class="category">{{ course.category }}</span>
        <span v-if="course.major" class="major">· {{ course.major }}</span>
        <el-tag class="difficulty" size="small" effect="plain" type="info">
          {{ difficultyLabel }}
        </el-tag>
      </div>

      <h3 class="course-title">{{ course.title }}</h3>

      <div v-if="tags.length > 0" class="course-tags">
        <el-tag v-for="tag in tags" :key="tag" size="small" effect="plain" round>{{ tag }}</el-tag>
      </div>

      <div class="course-footer">
        <span class="price">{{ formatPrice(course.priceCent) }}</span>
        <span class="students">{{ studentsText }}</span>
      </div>

      <p class="course-teacher">{{ teacherName }}</p>
    </div>
  </router-link>
</template>

<style scoped>
.course-card {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid var(--cl-border);
  border-radius: var(--cl-radius-sm);
  background: var(--cl-surface);
  box-shadow: var(--cl-shadow-sm);
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
}

.course-card:hover {
  transform: translateY(-2px);
  border-color: var(--cl-border-strong);
  box-shadow: var(--cl-shadow-md);
}

.course-card:focus-visible {
  outline: 2px solid var(--cl-focus);
  outline-offset: 3px;
}

.course-cover {
  position: relative;
  display: grid;
  aspect-ratio: 16 / 9;
  place-items: center;
  background: linear-gradient(135deg, var(--cl-primary-soft), var(--cl-accent-soft));
  overflow: hidden;
}

.course-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.22s ease;
}

.course-card:hover .course-cover img {
  transform: scale(1.02);
}

.cover-fallback {
  font-size: 40px;
  font-weight: 700;
  color: var(--cl-primary);
}

.status-tag {
  position: absolute;
  top: 10px;
  left: 10px;
}

.course-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 8px;
  padding: 14px 16px 16px;
}

.course-meta {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--cl-muted);
  font-size: 12px;
}

.course-meta .category {
  color: var(--cl-primary);
  font-weight: 600;
}

.course-meta .difficulty {
  margin-left: auto;
}

.course-title {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  color: var(--cl-ink);
  font-size: 16px;
  font-weight: 700;
  line-height: 1.42;
  min-height: 45px;
}

.course-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.course-footer {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-top: auto;
  padding-top: 6px;
}

.course-footer .price {
  font-size: 19px;
}

.students {
  color: var(--cl-muted);
  font-size: 12px;
}

.course-teacher {
  color: var(--cl-muted);
  font-size: 13px;
}

@media (prefers-reduced-motion: reduce) {
  .course-card,
  .course-cover img {
    transition: none;
  }
}
</style>
