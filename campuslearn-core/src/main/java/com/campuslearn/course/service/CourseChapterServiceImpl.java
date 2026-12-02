package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.tx.AfterCommitRunner;
import com.campuslearn.course.api.CourseChaptersChangedEvent;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.dto.ChapterCreateRequest;
import com.campuslearn.course.dto.ChapterReorderRequest;
import com.campuslearn.course.dto.ChapterUpdateRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseChapter;
import com.campuslearn.course.mapper.CourseChapterMapper;
import com.campuslearn.course.vo.ChapterAdminVO;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 章节/课时管理实现：教师仅本人课程，OPERATOR/ADMIN 全部；删除为软删除。
 *
 * <p>BLK-03：章节写操作事务提交后失效课程详情缓存（与 {@code CourseCommandService} 一致），
 * 避免公开课程详情最长 300s 陈旧。
 *
 * <p>MAJ-06/D-L-19：章节集合变化（新增/软删除）在事务内发布
 * {@link CourseChaptersChangedEvent}，由 learning 模块在提交后重算学习档案章节统计。
 */
@Service
public class CourseChapterServiceImpl implements CourseChapterService {

    /** 单课程章节上限（MIN-02）：读取/排序均在此上限内，避免无界查询。 */
    private static final int CHAPTER_LIMIT = 500;
    /** 单次排序请求上限（MAJ-01，与契约 §4.7.4 一致）。 */
    private static final int REORDER_MAX = 200;

    private final CourseChapterMapper chapterMapper;
    private final CourseQueryService courseQueryService;
    private final CourseCache courseCache;
    private final ApplicationEventPublisher eventPublisher;

    public CourseChapterServiceImpl(CourseChapterMapper chapterMapper, CourseQueryService courseQueryService,
                                    CourseCache courseCache, ApplicationEventPublisher eventPublisher) {
        this.chapterMapper = chapterMapper;
        this.courseQueryService = courseQueryService;
        this.courseCache = courseCache;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public List<ChapterAdminVO> listForManage(long courseId, boolean includeDeleted) {
        requireManageable(courseId);
        LambdaQueryWrapper<CourseChapter> wrapper = new LambdaQueryWrapper<CourseChapter>()
                .eq(CourseChapter::getCourseId, courseId);
        if (!includeDeleted) {
            wrapper.eq(CourseChapter::getDeleted, false);
        }
        wrapper.orderByAsc(CourseChapter::getSortOrder).orderByAsc(CourseChapter::getId)
                .last("LIMIT " + CHAPTER_LIMIT);
        return chapterMapper.selectList(wrapper).stream().map(this::toVO).toList();
    }

    @Override
    @Transactional
    public ChapterAdminVO create(long courseId, ChapterCreateRequest request) {
        requireManageable(courseId);
        CourseChapter chapter = new CourseChapter();
        chapter.setCourseId(courseId);
        chapter.setTitle(request.title());
        chapter.setVideoUrl(request.videoUrl());
        chapter.setFreePreview(Boolean.TRUE.equals(request.freePreview()));
        chapter.setDeleted(false);
        chapter.setSortOrder(request.sortOrder() == null ? nextSortOrder(courseId) : request.sortOrder());
        chapterMapper.insert(chapter);
        evictDetailAfterCommit(courseId);
        // 章节集合变化：提交后由 learning 重算学习档案统计（MAJ-06）
        eventPublisher.publishEvent(new CourseChaptersChangedEvent(courseId));
        return toVO(chapter);
    }

    @Override
    @Transactional
    public ChapterAdminVO update(long courseId, long chapterId, ChapterUpdateRequest request) {
        requireManageable(courseId);
        CourseChapter chapter = requireChapter(courseId, chapterId);
        if (request.title() != null && !request.title().isBlank()) {
            chapter.setTitle(request.title());
        }
        if (request.videoUrl() != null) {
            chapter.setVideoUrl(request.videoUrl());
        }
        if (request.freePreview() != null) {
            chapter.setFreePreview(request.freePreview());
        }
        if (request.sortOrder() != null) {
            chapter.setSortOrder(request.sortOrder());
        }
        chapterMapper.updateById(chapter);
        evictDetailAfterCommit(courseId);
        return toVO(chapter);
    }

    @Override
    @Transactional
    public void reorder(long courseId, ChapterReorderRequest request) {
        requireManageable(courseId);
        List<Long> requestIds = request.chapterIds();
        Set<Long> distinctIds = new LinkedHashSet<>(requestIds);
        if (distinctIds.size() != requestIds.size()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "章节排序列表包含重复章节");
        }
        if (requestIds.size() > REORDER_MAX) {
            throw new BizException(ErrorCode.PARAM_INVALID, "章节排序列表最多 " + REORDER_MAX + " 条");
        }
        List<CourseChapter> chapters = chapterMapper.selectList(new LambdaQueryWrapper<CourseChapter>()
                .eq(CourseChapter::getCourseId, courseId)
                .eq(CourseChapter::getDeleted, false)
                .last("LIMIT " + CHAPTER_LIMIT));
        if (chapters.size() != distinctIds.size()
                || !chapters.stream().map(CourseChapter::getId).collect(Collectors.toSet()).equals(distinctIds)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "章节排序列表与课程章节不一致");
        }
        // MAJ-01：单条批量 UPDATE（FIELD(id, ...) 返回 1..N），禁止循环逐条 updateById
        chapterMapper.updateSortOrders(courseId, requestIds);
        evictDetailAfterCommit(courseId);
    }

    @Override
    @Transactional
    public void delete(long courseId, long chapterId, boolean force) {
        Course course = requireManageable(courseId);
        CourseChapter chapter = requireChapter(courseId, chapterId);
        int learners = course.getStudentCount() == null ? 0 : course.getStudentCount();
        if (learners > 0 && !force) {
            throw new BizException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "该课程已有 " + learners + " 名学习者，删除需二次确认（force=true，软删除并保留学习进度）");
        }
        chapter.setDeleted(true);
        chapter.setDeletedAt(LocalDateTime.now());
        chapterMapper.updateById(chapter);
        evictDetailAfterCommit(courseId);
        // 章节集合变化：提交后由 learning 重算学习档案统计（MAJ-06；不触发误完成）
        eventPublisher.publishEvent(new CourseChaptersChangedEvent(courseId));
    }

    private void evictDetailAfterCommit(long courseId) {
        AfterCommitRunner.run(() -> courseCache.evictDetail(courseId));
    }

    private Course requireManageable(long courseId) {
        Course course = courseQueryService.requireCourse(courseId);
        UserPrincipal user = CurrentUser.get();
        if (user.role() == Role.ADMIN || user.role() == Role.OPERATOR) {
            return course;
        }
        if (user.role() == Role.TEACHER && Objects.equals(course.getTeacherId(), user.userId())) {
            return course;
        }
        throw new BizException(ErrorCode.FORBIDDEN, "只能管理本人课程的章节");
    }

    /**
     * 管理路径必须命中未删除章节（MIN-03）：已软删除章节只允许在 includeDeleted 列表查看。
     */
    private CourseChapter requireChapter(long courseId, long chapterId) {
        CourseChapter chapter = chapterMapper.selectById(chapterId);
        if (chapter == null || !Objects.equals(chapter.getCourseId(), courseId)
                || Boolean.TRUE.equals(chapter.getDeleted())) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "章节不存在");
        }
        return chapter;
    }

    private int nextSortOrder(long courseId) {
        List<CourseChapter> chapters = chapterMapper.selectList(new LambdaQueryWrapper<CourseChapter>()
                .eq(CourseChapter::getCourseId, courseId)
                .eq(CourseChapter::getDeleted, false)
                .last("LIMIT " + CHAPTER_LIMIT));
        return chapters.stream().map(CourseChapter::getSortOrder)
                .filter(Objects::nonNull).max(Integer::compareTo).orElse(0) + 1;
    }

    private ChapterAdminVO toVO(CourseChapter chapter) {
        return new ChapterAdminVO(chapter.getId(), chapter.getTitle(),
                chapter.getSortOrder() == null ? 0 : chapter.getSortOrder(),
                chapter.getVideoUrl(), Boolean.TRUE.equals(chapter.getFreePreview()),
                Boolean.TRUE.equals(chapter.getDeleted()),
                chapter.getDeletedAt() == null ? null
                        : chapter.getDeletedAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime());
    }
}
