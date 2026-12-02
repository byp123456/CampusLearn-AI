import { describe, expect, it } from 'vitest'

import type { ChapterAdminVO } from '@/api/types'
import {
  canMoveChapter,
  chapterFormFromVO,
  chapterFormIssues,
  createEmptyChapterForm,
  moveChapterIds,
  parseChapterSortOrder,
  toChapterCreateRequest,
  toChapterUpdateRequest
} from './chapterAdminRules'

/**
 * M1.8 章节管理纯函数测试：表单校验/载荷构造/上下移动顺序/边界。
 * 规则镜像后端 `ChapterCreateRequest`/`ChapterUpdateRequest`/`ChapterReorderRequest`。
 */

const CHAPTERS: ChapterAdminVO[] = [
  { chapterId: 30001, title: '第 1 章', sortOrder: 1, freePreview: true, deleted: false },
  { chapterId: 30002, title: '第 2 章', sortOrder: 2, freePreview: false, deleted: false },
  { chapterId: 30003, title: '第 3 章', sortOrder: 3, freePreview: false, deleted: false }
]

describe('章节表单（M1.8）', () => {
  it('标题必填、排序为 ≥0 整数、视频地址有上限', () => {
    const empty = createEmptyChapterForm()
    expect(chapterFormIssues(empty)[0].message).toContain('请填写章节标题')

    const longTitle = { ...empty, title: 'x'.repeat(129) }
    expect(chapterFormIssues(longTitle)[0].message).toContain('128')

    expect(chapterFormIssues({ ...empty, title: '第 1 章', sortOrder: 'abc' })[0].message).toContain(
      '0–9999'
    )
    expect(
      chapterFormIssues({ ...empty, title: '第 1 章', videoUrl: `https://x/${'a'.repeat(1100)}` })[0]
        .message
    ).toContain('1024')

    expect(chapterFormIssues({ ...empty, title: '第 1 章', sortOrder: '' })).toEqual([])
    expect(chapterFormIssues({ ...empty, title: '第 1 章', sortOrder: '0' })).toEqual([])
  })

  it('排序解析：空串 → null（服务端追加）；负数/小数非法', () => {
    expect(parseChapterSortOrder('')).toEqual({ valid: true, value: null })
    expect(parseChapterSortOrder(' 3 ')).toEqual({ valid: true, value: 3 })
    expect(parseChapterSortOrder('-1').valid).toBe(false)
    expect(parseChapterSortOrder('1.5').valid).toBe(false)
    expect(parseChapterSortOrder('10000').valid).toBe(false)
  })

  it('编辑回填与请求载荷：创建时 freePreview 显式传布尔；更新时 videoUrl 空格归一', () => {
    const chapter: ChapterAdminVO = {
      chapterId: 30001,
      title: '第 1 章',
      sortOrder: 1,
      videoUrl: 'https://oss.example.com/a.mp4',
      freePreview: true,
      deleted: false
    }
    const form = chapterFormFromVO(chapter)
    expect(form).toEqual({
      title: '第 1 章',
      sortOrder: '1',
      videoUrl: 'https://oss.example.com/a.mp4',
      freePreview: true
    })

    expect(toChapterCreateRequest({ ...form, sortOrder: '' })).toEqual({
      title: '第 1 章',
      videoUrl: 'https://oss.example.com/a.mp4',
      freePreview: true
    })
    expect(toChapterUpdateRequest({ ...form, videoUrl: '  ' })).toEqual({
      title: '第 1 章',
      sortOrder: 1,
      videoUrl: '',
      freePreview: true
    })
  })
})

describe('章节排序（上移/下移 → 全量 chapterIds）', () => {
  it('中间项上移/下移交换相邻顺序', () => {
    expect(moveChapterIds(CHAPTERS, 1, 'up')).toEqual([30002, 30001, 30003])
    expect(moveChapterIds(CHAPTERS, 1, 'down')).toEqual([30001, 30003, 30002])
  })

  it('首项上移末项下移越界 → null（不发请求）', () => {
    expect(moveChapterIds(CHAPTERS, 0, 'up')).toBeNull()
    expect(moveChapterIds(CHAPTERS, 2, 'down')).toBeNull()
    expect(moveChapterIds(CHAPTERS, 9, 'up')).toBeNull()
    expect(canMoveChapter(CHAPTERS, 0, 'up')).toBe(false)
    expect(canMoveChapter(CHAPTERS, 0, 'down')).toBe(true)
    expect(canMoveChapter(CHAPTERS, 2, 'down')).toBe(false)
  })
})
