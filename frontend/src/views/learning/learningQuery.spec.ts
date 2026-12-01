import { describe, expect, it } from 'vitest'

import {
  buildLearningCoursesApiParams,
  buildLearningQuery,
  buildLearningRecordQuery,
  buildLearningRecordsApiParams,
  createDefaultLearningQuery,
  createDefaultLearningRecordQuery,
  parseLearningQuery,
  parseLearningRecordQuery
} from './learningQuery'

describe('我的学习列表：URL ↔ 查询状态（M1.7）', () => {
  it('默认：ALL + 第 1 页 + 每页 10，不写入 URL', () => {
    const state = createDefaultLearningQuery()
    expect(state).toEqual({ status: 'ALL', page: 1, pageSize: 10 })
    expect(buildLearningQuery(state)).toEqual({})
  })

  it('筛选与分页同步到 URL；默认值省略', () => {
    expect(buildLearningQuery({ status: 'COMPLETED', page: 2, pageSize: 20 })).toEqual({
      status: 'COMPLETED',
      page: '2',
      pageSize: '20'
    })
  })

  it('解析：非法状态回退 ALL，非法分页收敛为默认值', () => {
    expect(
      parseLearningQuery({ status: 'completed', page: '3', pageSize: '50' })
    ).toEqual({ status: 'COMPLETED', page: 3, pageSize: 50 })
    expect(parseLearningQuery({ status: 'UNKNOWN', page: '0', pageSize: '1000' })).toEqual({
      status: 'ALL',
      page: 1,
      pageSize: 100
    })
    expect(parseLearningQuery({})).toEqual({ status: 'ALL', page: 1, pageSize: 10 })
  })

  it('接口参数：ALL 不传 status，其余状态透传', () => {
    expect(buildLearningCoursesApiParams({ status: 'ALL', page: 1, pageSize: 10 })).toEqual({
      page: 1,
      pageSize: 10,
      status: undefined
    })
    for (const status of ['NOT_STARTED', 'IN_PROGRESS', 'COMPLETED'] as const) {
      expect(buildLearningCoursesApiParams({ status, page: 2, pageSize: 10 })).toEqual({
        page: 2,
        pageSize: 10,
        status
      })
    }
  })
})

describe('学习记录：URL ↔ 查询状态（M1.7）', () => {
  it('默认不筛选类型', () => {
    expect(createDefaultLearningRecordQuery()).toEqual({ recordType: '', page: 1, pageSize: 10 })
    expect(buildLearningRecordQuery(createDefaultLearningRecordQuery())).toEqual({})
  })

  it('类型与分页写入 URL 并可回读', () => {
    expect(buildLearningRecordQuery({ recordType: 'COMPLETE', page: 2, pageSize: 10 })).toEqual({
      recordType: 'COMPLETE',
      page: '2'
    })
    expect(parseLearningRecordQuery({ recordType: 'complete', page: '2' })).toEqual({
      recordType: 'COMPLETE',
      page: 2,
      pageSize: 10
    })
    expect(parseLearningRecordQuery({ recordType: 'bogus' })).toEqual({
      recordType: '',
      page: 1,
      pageSize: 10
    })
  })

  it('接口参数：recordType 为空时省略', () => {
    expect(buildLearningRecordsApiParams({ recordType: '', page: 1, pageSize: 10 })).toEqual({
      page: 1,
      pageSize: 10,
      recordType: undefined
    })
    expect(
      buildLearningRecordsApiParams({ recordType: 'START', page: 1, pageSize: 10 })
    ).toEqual({ page: 1, pageSize: 10, recordType: 'START' })
  })
})
