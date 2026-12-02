package com.campuslearn.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.config.MybatisTestSupport;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.dto.ChapterCreateRequest;
import com.campuslearn.course.dto.ChapterReorderRequest;
import com.campuslearn.course.dto.ChapterUpdateRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseChapter;
import com.campuslearn.course.mapper.CourseChapterMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 章节管理单元测试（BLK-03 缓存失效 / MAJ-01 排序校验与批量更新 / MIN-02/03 上限与软删除过滤）。
 */
@ExtendWith(MockitoExtension.class)
class CourseChapterServiceTest {

    @Mock
    private CourseChapterMapper chapterMapper;
    @Mock
    private CourseQueryService courseQueryService;
    @Mock
    private CourseCache courseCache;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private CourseChapterServiceImpl service;

    @BeforeAll
    static void initMybatisLambdaCache() {
        MybatisTestSupport.initTableInfo(CourseChapter.class);
    }

    @BeforeEach
    void setUp() {
        service = new CourseChapterServiceImpl(chapterMapper, courseQueryService, courseCache, eventPublisher);
        authenticate(10L, Role.TEACHER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void teacherShouldCreateChapterInOwnCourseAndEvictCache() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        when(chapterMapper.selectList(any())).thenReturn(List.of());
        when(chapterMapper.insert(any(CourseChapter.class))).thenAnswer(invocation -> {
            invocation.<CourseChapter>getArgument(0).setId(100L);
            return 1;
        });

        var vo = service.create(1L, new ChapterCreateRequest("第一章", null, null, true));

        assertThat(vo.chapterId()).isEqualTo(100L);
        assertThat(vo.sortOrder()).isEqualTo(1);
        assertThat(vo.freePreview()).isTrue();
        ArgumentCaptor<CourseChapter> captor = ArgumentCaptor.forClass(CourseChapter.class);
        verify(chapterMapper).insert(captor.capture());
        assertThat(captor.getValue().getDeleted()).isFalse();
        // BLK-03：写后失效课程详情缓存
        verify(courseCache).evictDetail(1L);
        // MAJ-06：章节集合变化 → 提交后重算学习统计事件
        verify(eventPublisher).publishEvent(any(Object.class));
    }

    @Test
    void createWithExplicitSortOrderShouldNotQueryNextOrder() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        when(chapterMapper.insert(any(CourseChapter.class))).thenAnswer(invocation -> {
            invocation.<CourseChapter>getArgument(0).setId(101L);
            return 1;
        });

        var vo = service.create(1L, new ChapterCreateRequest("第一章", 3, "https://cdn/v.mp4", true));

        assertThat(vo.sortOrder()).isEqualTo(3);
        assertThat(vo.videoUrl()).isEqualTo("https://cdn/v.mp4");
        verify(chapterMapper, never()).selectList(any());
    }

    @Test
    void otherTeacherShouldNotManageChapters() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 99L, 0));

        assertThatThrownBy(() -> service.create(1L, new ChapterCreateRequest("第一章", 1, null, false)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(chapterMapper, never()).insert(any(CourseChapter.class));
    }

    @Test
    void updateSuccessShouldApplyFieldsAndEvictCache() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        when(chapterMapper.selectById(100L)).thenReturn(chapter(100L, 1L));
        when(chapterMapper.updateById(any(CourseChapter.class))).thenReturn(1);

        var vo = service.update(1L, 100L,
                new ChapterUpdateRequest("新标题", 2, "https://cdn/new.mp4", true));

        assertThat(vo.title()).isEqualTo("新标题");
        assertThat(vo.videoUrl()).isEqualTo("https://cdn/new.mp4");
        assertThat(vo.freePreview()).isTrue();
        assertThat(vo.sortOrder()).isEqualTo(2);
        verify(courseCache).evictDetail(1L);
    }

    @Test
    void updateShouldRejectAlreadyDeletedChapter() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        CourseChapter deleted = chapter(100L, 1L);
        deleted.setDeleted(true);
        when(chapterMapper.selectById(100L)).thenReturn(deleted);

        assertThatThrownBy(() -> service.update(1L, 100L, new ChapterUpdateRequest("标题", null, null, null)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verify(chapterMapper, never()).updateById(any(CourseChapter.class));
    }

    @Test
    void listForManageShouldFilterDeletedByDefaultAndIncludeWhenAsked() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        when(chapterMapper.selectList(any())).thenReturn(List.of(chapter(100L, 1L)));

        service.listForManage(1L, false);
        service.listForManage(1L, true);

        ArgumentCaptor<LambdaQueryWrapper<CourseChapter>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(chapterMapper, org.mockito.Mockito.times(2)).selectList(captor.capture());
        assertThat(captor.getAllValues().get(0).getSqlSegment()).contains("deleted");
        assertThat(captor.getAllValues().get(0).getSqlSegment()).contains("LIMIT 500");
        assertThat(captor.getAllValues().get(1).getSqlSegment()).doesNotContain("deleted =");
    }

    @Test
    void deleteWithLearnersShouldRequireForce() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 5));
        when(chapterMapper.selectById(100L)).thenReturn(chapter(100L, 1L));

        assertThatThrownBy(() -> service.delete(1L, 100L, false))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
        verify(chapterMapper, never()).updateById(any(CourseChapter.class));
        verify(courseCache, never()).evictDetail(anyLong());
    }

    @Test
    void forcedDeleteShouldSoftDeleteChapterEvictCacheAndPublishEvent() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 5));
        when(chapterMapper.selectById(100L)).thenReturn(chapter(100L, 1L));
        when(chapterMapper.updateById(any(CourseChapter.class))).thenReturn(1);

        service.delete(1L, 100L, true);

        ArgumentCaptor<CourseChapter> captor = ArgumentCaptor.forClass(CourseChapter.class);
        verify(chapterMapper).updateById(captor.capture());
        assertThat(captor.getValue().getDeleted()).isTrue();
        assertThat(captor.getValue().getDeletedAt()).isNotNull();
        verify(courseCache).evictDetail(1L);
        verify(eventPublisher).publishEvent(any(Object.class));
    }

    @Test
    void deleteRepeatedShouldReturn3001() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        CourseChapter deleted = chapter(100L, 1L);
        deleted.setDeleted(true);
        when(chapterMapper.selectById(100L)).thenReturn(deleted);

        assertThatThrownBy(() -> service.delete(1L, 100L, true))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    }

    @Test
    void reorderSuccessShouldBatchUpdateAndEvictCache() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        when(chapterMapper.selectList(any())).thenReturn(List.of(chapter(100L, 1L), chapter(101L, 1L)));
        when(chapterMapper.updateSortOrders(eq(1L), eq(List.of(101L, 100L)))).thenReturn(2);

        service.reorder(1L, new ChapterReorderRequest(List.of(101L, 100L)));

        // MAJ-01：单条批量 UPDATE，禁止逐章 updateById
        verify(chapterMapper).updateSortOrders(1L, List.of(101L, 100L));
        verify(chapterMapper, never()).updateById(any(CourseChapter.class));
        verify(courseCache).evictDetail(1L);
    }

    @Test
    void reorderShouldRejectDuplicateChapterIds() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));

        assertThatThrownBy(() -> service.reorder(1L, new ChapterReorderRequest(List.of(100L, 100L))))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verify(chapterMapper, never()).updateSortOrders(anyLong(), any());
    }

    @Test
    void reorderShouldRejectMismatchedChapterList() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        when(chapterMapper.selectList(any())).thenReturn(List.of(chapter(100L, 1L), chapter(101L, 1L)));

        // 缺 id
        assertThatThrownBy(() -> service.reorder(1L, new ChapterReorderRequest(List.of(100L))))
                .isInstanceOf(BizException.class);
        // 多 id（含不存在的/已删除的 id）
        assertThatThrownBy(() -> service.reorder(1L,
                new ChapterReorderRequest(List.of(100L, 101L, 999L))))
                .isInstanceOf(BizException.class);
    }

    @Test
    void reorderShouldRejectOverLimitList() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(1L, 10L, 0));
        List<Long> ids = new ArrayList<>();
        for (long id = 1; id <= 201; id++) {
            ids.add(id);
        }

        assertThatThrownBy(() -> service.reorder(1L, new ChapterReorderRequest(ids)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    private Course course(long id, long teacherId, int studentCount) {
        Course course = new Course();
        course.setId(id);
        course.setTeacherId(teacherId);
        course.setStudentCount(studentCount);
        return course;
    }

    private CourseChapter chapter(long id, long courseId) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(courseId);
        chapter.setTitle("章节");
        chapter.setSortOrder(1);
        chapter.setDeleted(false);
        return chapter;
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}
