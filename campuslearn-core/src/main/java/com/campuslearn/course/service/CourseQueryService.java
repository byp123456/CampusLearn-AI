package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Difficulty;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.util.TagNormalizer;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.converter.CourseConverter;
import com.campuslearn.course.dto.CourseListQuery;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseChapter;
import com.campuslearn.course.mapper.CourseChapterMapper;
import com.campuslearn.course.mapper.CourseMapper;
import com.campuslearn.course.vo.ChapterVO;
import com.campuslearn.course.vo.CourseDetailVO;
import com.campuslearn.course.vo.CourseSummaryVO;
import com.campuslearn.user.api.UserQueryService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 课程查询服务：公开列表/详情（含可见性）、后台/教师管理列表、详情 cache-aside。
 */
@Service
public class CourseQueryService implements com.campuslearn.course.api.CourseQueryApi {

    /** 热门课程硬上限（AI 降级兜底展示 ≤5，防御性放大到 20 仍防全表返回）。 */
    static final int MAX_HOT_COURSES = 20;

    private final CourseMapper courseMapper;
    private final CourseChapterMapper chapterMapper;
    private final UserQueryService userQueryService;
    private final CourseConverter courseConverter;
    private final CourseCache courseCache;

    public CourseQueryService(CourseMapper courseMapper, CourseChapterMapper chapterMapper,
                              UserQueryService userQueryService, CourseConverter courseConverter,
                              CourseCache courseCache) {
        this.courseMapper = courseMapper;
        this.chapterMapper = chapterMapper;
        this.userQueryService = userQueryService;
        this.courseConverter = courseConverter;
        this.courseCache = courseCache;
    }

    /**
     * 公开课程列表（COURSE-01）：仅上架课程；筛选/排序/分页上限由 PageGuard 守门。
     */
    public PageResult<CourseSummaryVO> list(CourseListQuery query) {
        PageGuard.validate(query.page(), query.pageSize());
        LambdaQueryWrapper<Course> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Course::getStatus, CourseStatus.ON_SHELF);
        applyFilters(wrapper, query);
        applySort(wrapper, query.sort());
        Page<Course> page = courseMapper.selectPage(new Page<>(query.page(), query.pageSize()), wrapper);
        return toSummaryPage(page);
    }

    /**
     * 管理列表：教师只看自己全部状态课程；OPERATOR/ADMIN 看全部。
     */
    public PageResult<CourseSummaryVO> listManaged(String keyword, String status, int page, int pageSize) {
        UserPrincipal user = CurrentUser.get();
        if (user.role() != Role.TEACHER && user.role() != Role.OPERATOR && user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        PageGuard.validate(page, pageSize);
        LambdaQueryWrapper<Course> wrapper = new LambdaQueryWrapper<>();
        if (user.role() == Role.TEACHER) {
            wrapper.eq(Course::getTeacherId, user.userId());
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(Course::getStatus, parseStatus(status));
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(Course::getTitle, keyword.trim());
        }
        wrapper.orderByDesc(Course::getUpdatedAt).orderByDesc(Course::getId);
        Page<Course> pageResult = courseMapper.selectPage(new Page<>(page, pageSize), wrapper);
        return toSummaryPage(pageResult);
    }

    /**
     * 课程详情（COURSE-02）：上架课程公开；未上架仅本人教师/管理员可见，否则 3002。
     *
     * <p>MAJ-08/D-L-18：缓存中保存**完整**详情快照，返回前按调用方视角裁剪
     * 非试看章节 {@code videoUrl}（非管理视角置 null）；教师本人/OPERATOR/ADMIN 保持全量。
     * 已开通学生通过 {@code GET /learning/courses/{id}} 获取全量 videoUrl。
     */
    public CourseDetailVO detail(long courseId) {
        Optional<CourseDetailVO> cached = courseCache.getDetail(courseId);
        if (cached.isPresent()) {
            return maskVideoUrls(cached.get());
        }
        CourseDetailVO detail = loadDetailFromDb(courseId);
        if (CourseStatus.ON_SHELF.name().equals(detail.status())) {
            courseCache.putDetail(detail);
        }
        return maskVideoUrls(detail);
    }

    /**
     * 绕过缓存的新鲜详情：写操作响应必须使用（N-01），避免事务内先读缓存返回旧值。
     */
    public CourseDetailVO detailFresh(long courseId) {
        return maskVideoUrls(loadDetailFromDb(courseId));
    }

    /**
     * 非管理视角（游客/学生/非本人教师）裁剪非试看章节视频直链（MAJ-08）。
     *
     * <p>仅用 {@link CurrentUser#optional()} 判断身份，不引入 course → learning 依赖。
     */
    private CourseDetailVO maskVideoUrls(CourseDetailVO detail) {
        if (canViewAllVideoUrls(detail) || detail.chapters() == null || detail.chapters().isEmpty()) {
            return detail;
        }
        boolean needsMasking = detail.chapters().stream()
                .anyMatch(chapter -> !chapter.freePreview() && chapter.videoUrl() != null);
        if (!needsMasking) {
            return detail;
        }
        List<ChapterVO> maskedChapters = detail.chapters().stream()
                .map(chapter -> chapter.freePreview() || chapter.videoUrl() == null
                        ? chapter
                        : new ChapterVO(chapter.chapterId(), chapter.title(), chapter.sortOrder(),
                        null, chapter.freePreview()))
                .toList();
        return new CourseDetailVO(detail.courseId(), detail.title(), detail.description(), detail.coverUrl(),
                detail.teacherId(), detail.teacherName(), detail.category(), detail.major(), detail.tags(),
                detail.difficulty(), detail.priceCent(), detail.studentCount(), detail.status(),
                detail.version(), maskedChapters, detail.createdAt());
    }

    private boolean canViewAllVideoUrls(CourseDetailVO detail) {
        Optional<UserPrincipal> current = CurrentUser.optional();
        if (current.isEmpty()) {
            return false;
        }
        return switch (current.get().role()) {
            case ADMIN, OPERATOR -> true;
            case TEACHER -> Objects.equals(detail.teacherId(), current.get().userId());
            default -> false;
        };
    }

    private CourseDetailVO loadDetailFromDb(long courseId) {
        Course course = requireCourse(courseId);
        assertVisible(course);
        List<ChapterVO> chapters = chapterMapper.selectList(new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseId, courseId)
                        .eq(CourseChapter::getDeleted, false)
                        .orderByAsc(CourseChapter::getSortOrder)
                        .orderByAsc(CourseChapter::getId))
                .stream()
                .map(courseConverter::toChapter)
                .toList();
        String teacherName = userQueryService.nicknameOf(course.getTeacherId()).orElse(null);
        return courseConverter.toDetail(course, teacherName, chapters);
    }

    /**
     * 学习模块课程视图：课程 + 章节 + 标签；不存在 3001（由学习模块决定上架/权益校验）。
     */
    @Override
    public com.campuslearn.course.api.CourseLearningInfo learningCourse(long courseId) {
        Course course = requireCourse(courseId);
        List<com.campuslearn.course.api.CourseLearningInfo.ChapterInfo> chapters =
                chapterMapper.selectList(new LambdaQueryWrapper<CourseChapter>()
                                .eq(CourseChapter::getCourseId, courseId)
                                .eq(CourseChapter::getDeleted, false)
                                .orderByAsc(CourseChapter::getSortOrder)
                                .orderByAsc(CourseChapter::getId))
                        .stream()
                        .map(chapter -> new com.campuslearn.course.api.CourseLearningInfo.ChapterInfo(
                                chapter.getId(), chapter.getTitle(),
                                chapter.getSortOrder() == null ? 0 : chapter.getSortOrder(),
                                chapter.getVideoUrl(), Boolean.TRUE.equals(chapter.getFreePreview())))
                        .toList();
        return new com.campuslearn.course.api.CourseLearningInfo(course.getId(), course.getTitle(),
                course.getCoverUrl(), course.getStatus() == null ? null : course.getStatus().name(),
                course.getPriceCent() == null ? 0 : course.getPriceCent(),
                course.getTeacherId() == null ? 0L : course.getTeacherId(),
                TagNormalizer.normalize(course.getTags()), chapters);
    }

    /**
     * 批量课程摘要（学习列表补标题/封面，避免 N+1）。
     */
    @Override
    public java.util.Map<Long, com.campuslearn.course.api.CourseBrief> courseBriefs(java.util.Collection<Long> courseIds) {
        if (courseIds == null || courseIds.isEmpty()) {
            return java.util.Map.of();
        }
        java.util.Map<Long, com.campuslearn.course.api.CourseBrief> result = new java.util.LinkedHashMap<>();
        for (Course course : courseMapper.selectBatchIds(courseIds)) {
            result.put(course.getId(), new com.campuslearn.course.api.CourseBrief(
                    course.getId(), course.getTitle(), course.getCoverUrl()));
        }
        return result;
    }

    /**
     * 批量章节信息（学习记录补章节标题，避免 N+1）。
     */
    @Override
    public java.util.Map<Long, com.campuslearn.course.api.CourseLearningInfo.ChapterInfo> chaptersByIds(
            java.util.Collection<Long> chapterIds) {
        if (chapterIds == null || chapterIds.isEmpty()) {
            return java.util.Map.of();
        }
        java.util.Map<Long, com.campuslearn.course.api.CourseLearningInfo.ChapterInfo> result = new java.util.LinkedHashMap<>();
        for (CourseChapter chapter : chapterMapper.selectBatchIds(chapterIds)) {
            result.put(chapter.getId(), new com.campuslearn.course.api.CourseLearningInfo.ChapterInfo(
                    chapter.getId(), chapter.getTitle(),
                    chapter.getSortOrder() == null ? 0 : chapter.getSortOrder(),
                    chapter.getVideoUrl(), Boolean.TRUE.equals(chapter.getFreePreview())));
        }
        return result;
    }

    /**
     * 热门上架课程（M2 T2.9 AI 降级兜底）：按学习人数降序取前 N 条。
     *
     * <p>只返回 {@code ON_SHELF}；{@code LIMIT} 强制收敛（≤{@value #MAX_HOT_COURSES}），
     * 走 {@code idx_courses_status_hot(status, student_count)} 覆盖过滤与排序。
     */
    @Override
    public List<com.campuslearn.course.api.CourseBrief> hotCourses(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_HOT_COURSES));
        List<Course> courses = courseMapper.selectList(new LambdaQueryWrapper<Course>()
                .eq(Course::getStatus, CourseStatus.ON_SHELF)
                .orderByDesc(Course::getStudentCount)
                .orderByDesc(Course::getId)
                .last("LIMIT " + safeLimit));
        return courses.stream()
                .map(course -> new com.campuslearn.course.api.CourseBrief(
                        course.getId(), course.getTitle(), course.getCoverUrl()))
                .toList();
    }

    /**
     * 下单用最小课程视图：不存在 3001；未上架 3002（供订单模块跨模块调用）。
     */
    @Override
    public com.campuslearn.course.api.CoursePurchaseInfo purchaseInfo(long courseId) {
        Course course = requireCourse(courseId);
        if (course.getStatus() != CourseStatus.ON_SHELF) {
            throw new BizException(ErrorCode.COURSE_NOT_ON_SHELF);
        }
        return new com.campuslearn.course.api.CoursePurchaseInfo(course.getId(), course.getTitle(),
                course.getPriceCent() == null ? 0 : course.getPriceCent(), course.getStatus().name());
    }

    Course requireCourse(long courseId) {
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "课程不存在");
        }
        return course;
    }

    private void assertVisible(Course course) {
        if (course.getStatus() == CourseStatus.ON_SHELF) {
            return;
        }
        Optional<UserPrincipal> current = CurrentUser.optional();
        boolean allowed = current.isPresent() && switch (current.get().role()) {
            case ADMIN, OPERATOR -> true;
            case TEACHER -> Objects.equals(course.getTeacherId(), current.get().userId());
            default -> false;
        };
        if (!allowed) {
            throw new BizException(ErrorCode.COURSE_NOT_ON_SHELF);
        }
    }

    private void applyFilters(LambdaQueryWrapper<Course> wrapper, CourseListQuery query) {
        if (query.category() != null && !query.category().isBlank()) {
            wrapper.eq(Course::getCategory, query.category());
        }
        if (query.major() != null && !query.major().isBlank()) {
            wrapper.eq(Course::getMajor, query.major());
        }
        if (query.difficulty() != null && !query.difficulty().isBlank()) {
            wrapper.eq(Course::getDifficulty, parseDifficulty(query.difficulty()));
        }
        if (query.minPrice() != null) {
            wrapper.ge(Course::getPriceCent, query.minPrice());
        }
        if (query.maxPrice() != null) {
            wrapper.le(Course::getPriceCent, query.maxPrice());
        }
        if (query.keyword() != null && !query.keyword().isBlank()) {
            wrapper.like(Course::getTitle, query.keyword().trim());
        }
        List<String> tags = TagNormalizer.normalize(query.tags());
        if (tags != null) {
            for (String tag : tags) {
                // 参数绑定，禁止把前端字符串直接拼进 SQL
                wrapper.apply("JSON_CONTAINS(tags, JSON_QUOTE({0}))", tag);
            }
        }
    }

    private void applySort(LambdaQueryWrapper<Course> wrapper, String sort) {
        String value = sort == null || sort.isBlank() ? "hot" : sort;
        switch (value) {
            case "hot" -> wrapper.orderByDesc(Course::getStudentCount).orderByDesc(Course::getId);
            case "new" -> wrapper.orderByDesc(Course::getCreatedAt).orderByDesc(Course::getId);
            case "price_asc" -> wrapper.orderByAsc(Course::getPriceCent).orderByDesc(Course::getId);
            case "price_desc" -> wrapper.orderByDesc(Course::getPriceCent).orderByDesc(Course::getId);
            default -> throw new BizException(ErrorCode.PARAM_INVALID,
                    "非法排序参数，仅支持 hot/new/price_asc/price_desc");
        }
    }

    private PageResult<CourseSummaryVO> toSummaryPage(Page<Course> page) {
        Map<Long, String> teacherNames = userQueryService.nicknamesOf(
                page.getRecords().stream().map(Course::getTeacherId).filter(Objects::nonNull).toList());
        List<CourseSummaryVO> records = page.getRecords().stream()
                .map(course -> courseConverter.toSummary(course, teacherNames.get(course.getTeacherId())))
                .toList();
        return new PageResult<>(records, page.getCurrent(), page.getSize(), page.getTotal(), page.getPages());
    }

    static Difficulty parseDifficulty(String value) {
        try {
            return Difficulty.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的难度：" + value);
        }
    }

    static CourseStatus parseStatus(String value) {
        try {
            return CourseStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "非法的课程状态：" + value);
        }
    }
}






