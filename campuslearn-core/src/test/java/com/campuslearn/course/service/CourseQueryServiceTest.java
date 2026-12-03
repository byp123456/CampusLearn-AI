package com.campuslearn.course.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Difficulty;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseBrief;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseQueryServiceTest {

    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseChapterMapper chapterMapper;
    @Mock
    private UserQueryService userQueryService;
    @Mock
    private CourseConverter courseConverter;
    @Mock
    private CourseCache courseCache;

    private CourseQueryService courseQueryService;

    @BeforeEach
    void setUp() {
        courseQueryService = new CourseQueryService(courseMapper, chapterMapper, userQueryService,
                courseConverter, courseCache);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listShouldPageAndEnrichTeacherNames() {
        Course course = course(CourseStatus.ON_SHELF, 10L);
        Page<Course> page = new Page<>(1, 10);
        page.setRecords(List.of(course));
        page.setTotal(1);
        when(courseMapper.selectPage(any(), any())).thenReturn(page);
        when(userQueryService.nicknamesOf(any())).thenReturn(Map.of(10L, "Teacher A"));
        when(courseConverter.toSummary(course, "Teacher A")).thenReturn(summary(1L));

        PageResult<CourseSummaryVO> result = courseQueryService.list(
                new CourseListQuery(null, null, null, null, null, null, "hot", null, 1, 10));

        assertThat(result.records()).hasSize(1);
        assertThat(result.total()).isEqualTo(1);
        verify(userQueryService).nicknamesOf(any());
    }

    @Test
    void listShouldRejectInvalidSort() {
        assertThatThrownBy(() -> courseQueryService.list(
                new CourseListQuery(null, null, null, null, null, null, "drop_table", null, 1, 10)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    @Test
    void hotCoursesShouldReturnOnShelfBriefsForAiFallback() {
        Course first = course(CourseStatus.ON_SHELF, 10L);
        first.setId(11L);
        first.setTitle("热门课程 A");
        first.setCoverUrl("https://cdn/a.png");
        first.setStudentCount(300);
        Course second = course(CourseStatus.ON_SHELF, 10L);
        second.setId(12L);
        second.setTitle("热门课程 B");
        second.setStudentCount(200);
        when(courseMapper.selectList(any())).thenReturn(List.of(first, second));

        List<CourseBrief> hotCourses = courseQueryService.hotCourses(5);

        assertThat(hotCourses).hasSize(2);
        assertThat(hotCourses.get(0).courseId()).isEqualTo(11L);
        assertThat(hotCourses.get(0).title()).isEqualTo("热门课程 A");
        assertThat(hotCourses.get(0).coverUrl()).isEqualTo("https://cdn/a.png");
        assertThat(hotCourses.get(1).courseId()).isEqualTo(12L);
        verify(courseMapper).selectList(any());
    }

    @Test
    void detailShouldReturnCacheHitWithoutTouchingDb() {
        CourseDetailVO cached = detail(CourseStatus.ON_SHELF, List.of(freeChapter(), paidChapter()));
        when(courseCache.getDetail(1L)).thenReturn(Optional.of(cached));

        CourseDetailVO result = courseQueryService.detail(1L);

        verify(courseMapper, never()).selectById(anyLong());
        // MAJ-08：游客命中缓存也必须裁剪非试看 videoUrl
        assertThat(result.chapters().get(0).videoUrl()).isEqualTo("https://cdn/free.mp4");
        assertThat(result.chapters().get(1).videoUrl()).isNull();
    }

    @Test
    void detailShouldCacheFullDetailAndMaskForGuest() {
        Course course = course(CourseStatus.ON_SHELF, 10L);
        when(courseCache.getDetail(1L)).thenReturn(Optional.empty());
        when(courseMapper.selectById(1L)).thenReturn(course);
        when(chapterMapper.selectList(any())).thenReturn(List.of());
        when(userQueryService.nicknameOf(10L)).thenReturn(Optional.of("Teacher A"));
        CourseDetailVO full = detail(CourseStatus.ON_SHELF, List.of(freeChapter(), paidChapter()));
        when(courseConverter.toDetail(course, "Teacher A", List.of())).thenReturn(full);

        CourseDetailVO result = courseQueryService.detail(1L);

        // 缓存保存完整快照；响应按游客视角裁剪（非试看章节 videoUrl=null）
        verify(courseCache).putDetail(full);
        assertThat(result.chapters().get(0).videoUrl()).isEqualTo("https://cdn/free.mp4");
        assertThat(result.chapters().get(1).videoUrl()).isNull();
    }

    @Test
    void detailShouldReturnFullVideoUrlsToOwnerTeacher() {
        authenticate(10L, Role.TEACHER);
        CourseDetailVO cached = detail(CourseStatus.ON_SHELF, List.of(freeChapter(), paidChapter()));
        when(courseCache.getDetail(1L)).thenReturn(Optional.of(cached));

        CourseDetailVO result = courseQueryService.detail(1L);

        assertThat(result.chapters()).allSatisfy(chapter -> assertThat(chapter.videoUrl()).isNotNull());
    }

    @Test
    void detailShouldReturnFullVideoUrlsToAdminAndOperator() {
        CourseDetailVO cached = detail(CourseStatus.ON_SHELF, List.of(freeChapter(), paidChapter()));
        when(courseCache.getDetail(1L)).thenReturn(Optional.of(cached));

        authenticate(1L, Role.ADMIN);
        assertThat(courseQueryService.detail(1L).chapters().get(1).videoUrl()).isNotNull();

        authenticate(2L, Role.OPERATOR);
        assertThat(courseQueryService.detail(1L).chapters().get(1).videoUrl()).isNotNull();
    }

    @Test
    void detailShouldMaskVideoUrlsForOtherTeacherAndStudent() {
        CourseDetailVO cached = detail(CourseStatus.ON_SHELF, List.of(freeChapter(), paidChapter()));
        when(courseCache.getDetail(1L)).thenReturn(Optional.of(cached));

        // 非本人教师
        authenticate(99L, Role.TEACHER);
        assertThat(courseQueryService.detail(1L).chapters().get(1).videoUrl()).isNull();

        // 已开通学生走公开详情同样被裁剪（全量 videoUrl 走 GET /learning/courses/{id}）
        authenticate(100L, Role.STUDENT);
        assertThat(courseQueryService.detail(1L).chapters().get(0).videoUrl())
                .isEqualTo("https://cdn/free.mp4");
        assertThat(courseQueryService.detail(1L).chapters().get(1).videoUrl()).isNull();
    }

    @Test
    void detailFreshShouldBypassCacheAndReturnDbValue() {
        Course course = course(CourseStatus.ON_SHELF, 10L);
        when(courseMapper.selectById(1L)).thenReturn(course);
        when(chapterMapper.selectList(any())).thenReturn(List.of());
        when(userQueryService.nicknameOf(10L)).thenReturn(Optional.of("Teacher A"));
        CourseDetailVO fresh = detail(CourseStatus.ON_SHELF, List.of());
        when(courseConverter.toDetail(course, "Teacher A", List.of())).thenReturn(fresh);

        assertThat(courseQueryService.detailFresh(1L)).isSameAs(fresh);
        verify(courseCache, never()).getDetail(anyLong());
        verify(courseCache, never()).putDetail(any());
    }

    @Test
    void draftCourseShouldBeHiddenFromGuest() {
        when(courseCache.getDetail(1L)).thenReturn(Optional.empty());
        when(courseMapper.selectById(1L)).thenReturn(course(CourseStatus.DRAFT, 10L));

        assertThatThrownBy(() -> courseQueryService.detail(1L))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.COURSE_NOT_ON_SHELF));
    }

    @Test
    void draftCourseShouldBeVisibleToOwnerTeacher() {
        authenticate(10L, Role.TEACHER);
        Course course = course(CourseStatus.DRAFT, 10L);
        when(courseCache.getDetail(1L)).thenReturn(Optional.empty());
        when(courseMapper.selectById(1L)).thenReturn(course);
        when(chapterMapper.selectList(any())).thenReturn(List.of());
        when(userQueryService.nicknameOf(10L)).thenReturn(Optional.of("Teacher A"));
        CourseDetailVO vo = detail(CourseStatus.DRAFT, List.of());
        when(courseConverter.toDetail(course, "Teacher A", List.of())).thenReturn(vo);

        assertThat(courseQueryService.detail(1L)).isSameAs(vo);
        verify(courseCache, never()).putDetail(any());
    }

    private Course course(CourseStatus status, long teacherId) {
        Course course = new Course();
        course.setId(1L);
        course.setTitle("Java 后端实战");
        course.setTeacherId(teacherId);
        course.setStatus(status);
        course.setDifficulty(Difficulty.INTERMEDIATE);
        course.setPriceCent(9900);
        course.setStudentCount(0);
        course.setVersion(0);
        return course;
    }

    private CourseSummaryVO summary(long id) {
        return new CourseSummaryVO(id, "t", null, "Teacher A", "backend", null, List.of(),
                "INTERMEDIATE", 9900, 0, "ON_SHELF");
    }

    private ChapterVO freeChapter() {
        return new ChapterVO(1L, "试看章", 1, "https://cdn/free.mp4", true);
    }

    private ChapterVO paidChapter() {
        return new ChapterVO(2L, "付费章", 2, "https://cdn/paid.mp4", false);
    }

    private CourseDetailVO detail(CourseStatus status, List<ChapterVO> chapters) {
        return new CourseDetailVO(1L, "t", null, null, 10L, "Teacher A", "backend", null,
                List.of(), "INTERMEDIATE", 9900, 0, status.name(), 0, chapters,
                OffsetDateTime.parse("2026-11-30T10:00:00+08:00"));
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}
