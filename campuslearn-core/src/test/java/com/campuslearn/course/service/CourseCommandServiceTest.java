package com.campuslearn.course.service;

import com.campuslearn.common.audit.service.AuditCommand;
import com.campuslearn.common.audit.service.AuditService;
import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.common.enums.Difficulty;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseStatusChangedEvent;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.dto.CourseCreateRequest;
import com.campuslearn.course.dto.CourseStatusRequest;
import com.campuslearn.course.dto.CourseUpdateRequest;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.mapper.CourseMapper;
import com.campuslearn.course.vo.ChapterVO;
import com.campuslearn.course.vo.CourseDetailVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCommandServiceTest {

    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseQueryService courseQueryService;
    @Mock
    private CourseCache courseCache;
    @Mock
    private AuditService auditService;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private CourseCommandService courseCommandService;

    @BeforeEach
    void setUp() {
        courseCommandService = new CourseCommandService(courseMapper, courseQueryService, courseCache, auditService,
                eventPublisher);
        authenticate(10L, Role.TEACHER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createShouldDefaultDraftAndBindTeacher() {
        when(courseMapper.insert(any(Course.class))).thenAnswer(invocation -> {
            invocation.<Course>getArgument(0).setId(1L);
            return 1;
        });
        when(courseQueryService.detailFresh(1L)).thenReturn(detail());

        courseCommandService.create(new CourseCreateRequest("Java 后端实战", "desc", null,
                "backend", "计算机", List.of("Java", "JAVA"), "INTERMEDIATE", 9900, null));

        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(courseMapper).insert(captor.capture());
        Course saved = captor.getValue();
        assertThat(saved.getTeacherId()).isEqualTo(10L);
        assertThat(saved.getStatus()).isEqualTo(CourseStatus.DRAFT);
        assertThat(saved.getDifficulty()).isEqualTo(Difficulty.INTERMEDIATE);
        assertThat(saved.getTags()).containsExactly("java");
        assertThat(saved.getStudentCount()).isZero();
        ArgumentCaptor<AuditCommand> auditCaptor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditService).record(auditCaptor.capture());
        assertThat(auditCaptor.getValue().action()).isEqualTo("COURSE_CREATE");
    }

    @Test
    void createShouldRejectStudent() {
        authenticate(20L, Role.STUDENT);

        assertThatThrownBy(() -> courseCommandService.create(new CourseCreateRequest("t2", null, null,
                "c", null, null, "BEGINNER", 0, null)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void updateShouldRejectOtherTeacher() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.DRAFT, 99L));

        assertThatThrownBy(() -> courseCommandService.update(1L, updateRequest()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(courseMapper, never()).updateById(any(Course.class));
    }

    @Test
    void updateShouldEvictCacheAndWriteAudit() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.ON_SHELF, 10L));
        when(courseMapper.updateById(any(Course.class))).thenReturn(1);
        when(courseQueryService.detailFresh(1L)).thenReturn(detail());

        courseCommandService.update(1L, updateRequest());

        verify(courseCache).evictDetail(1L);
        ArgumentCaptor<AuditCommand> captor = ArgumentCaptor.forClass(AuditCommand.class);
        verify(auditService).record(captor.capture());
        assertThat(captor.getValue().action()).isEqualTo("COURSE_UPDATE");
    }

    @Test
    void updateShouldReturn5001OnVersionConflict() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.DRAFT, 10L));
        when(courseMapper.updateById(any(Course.class))).thenReturn(0);

        assertThatThrownBy(() -> courseCommandService.update(1L, updateRequest()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
        verify(courseCache, never()).evictDetail(1L);
    }

    @Test
    void offShelfShouldRequireConfirm() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.ON_SHELF, 10L));

        assertThatThrownBy(() -> courseCommandService.changeStatus(1L,
                new CourseStatusRequest("OFF_SHELF", "违规", false)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        verify(courseMapper, never()).updateById(any(Course.class));
    }

    @Test
    void illegalStatusTransitionShouldThrow4002() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.DRAFT, 10L));

        assertThatThrownBy(() -> courseCommandService.changeStatus(1L,
                new CourseStatusRequest("OFF_SHELF", null, true)))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ORDER_STATE_ILLEGAL));
    }

    @Test
    void onShelfShouldPublishAndEvictCache() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.DRAFT, 10L));
        when(courseMapper.updateById(any(Course.class))).thenReturn(1);
        when(courseQueryService.detailFresh(1L)).thenReturn(detail());

        courseCommandService.changeStatus(1L, new CourseStatusRequest("ON_SHELF", null, false));

        verify(courseCache).evictDetail(1L);
        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(courseMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(CourseStatus.ON_SHELF);
        ArgumentCaptor<CourseStatusChangedEvent> eventCaptor =
                ArgumentCaptor.forClass(CourseStatusChangedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().courseId()).isEqualTo(1L);
        assertThat(eventCaptor.getValue().onShelf()).isTrue();
    }

    @Test
    void offShelfShouldPublishOnShelfFalseEventForRagSync() {
        when(courseQueryService.requireCourse(1L)).thenReturn(course(CourseStatus.ON_SHELF, 10L));
        when(courseMapper.updateById(any(Course.class))).thenReturn(1);
        when(courseQueryService.detailFresh(1L)).thenReturn(detail());

        courseCommandService.changeStatus(1L, new CourseStatusRequest("OFF_SHELF", "违规", true));

        ArgumentCaptor<CourseStatusChangedEvent> eventCaptor =
                ArgumentCaptor.forClass(CourseStatusChangedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().onShelf()).isFalse();
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }

    private Course course(CourseStatus status, long teacherId) {
        Course course = new Course();
        course.setId(1L);
        course.setTitle("Java 后端实战");
        course.setTeacherId(teacherId);
        course.setStatus(status);
        course.setDifficulty(Difficulty.INTERMEDIATE);
        course.setPriceCent(9900);
        course.setVersion(0);
        return course;
    }

    private CourseUpdateRequest updateRequest() {
        return new CourseUpdateRequest("Java 后端实战 II", null, null, "backend", null,
                null, "INTERMEDIATE", 12900, 0);
    }

    private CourseDetailVO detail() {
        return new CourseDetailVO(1L, "Java 后端实战", null, null, 10L, "Teacher A", "backend", null,
                List.of(), "INTERMEDIATE", 9900, 0, "DRAFT", 0, List.<ChapterVO>of(),
                OffsetDateTime.parse("2026-11-30T10:00:00+08:00"));
    }
}


