package com.campuslearn.course.service;

import com.campuslearn.course.dto.ChapterCreateRequest;
import com.campuslearn.course.dto.ChapterReorderRequest;
import com.campuslearn.course.dto.ChapterUpdateRequest;
import com.campuslearn.course.vo.ChapterAdminVO;

import java.util.List;

/**
 * 教师端章节/课时管理（单层学习单元，P0 决策 D-L-12）。
 */
public interface CourseChapterService {

    List<ChapterAdminVO> listForManage(long courseId, boolean includeDeleted);

    ChapterAdminVO create(long courseId, ChapterCreateRequest request);

    ChapterAdminVO update(long courseId, long chapterId, ChapterUpdateRequest request);

    void reorder(long courseId, ChapterReorderRequest request);

    /**
     * 软删除章节：课程已有学习者时需 force=true（保留学习进度，完成状态不回退）。
     */
    void delete(long courseId, long chapterId, boolean force);
}
