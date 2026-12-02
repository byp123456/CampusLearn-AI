package com.campuslearn.learning.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.mapper.LearningChapterProgressMapper;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.user.api.UserQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 教师端学生学习进度单元测试：权限、非法状态 1001（MAJ-02）、按当前章节重算（MAJ-06）。
 */
@ExtendWith(MockitoExtension.class)
class LearningOverviewServiceImplTest {

    @Mock
    private LearningEnrollmentMapper enrollmentMapper;
    @Mock
    private LearningChapterProgressMapper chapterProgressMapper;
    @Mock
    private CourseQueryApi courseQueryApi;
    @Mock
    private UserQueryService userQueryService;

    private LearningOverviewServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new LearningOverviewServiceImpl(enrollmentMapper, chapterProgressMapper,
                courseQueryApi, userQueryService);
        authenticate(10L, Role.TEACHER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void teacherShouldPageStudentsWithNicknamesAndRecalculatedStats() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 10L, 3));
        LearningEnrollment enrollment = new LearningEnrollment();
        enrollment.setUserId(100L);
        enrollment.setStatus(LearningStatus.IN_PROGRESS);
        enrollment.setProgressPercent(40);
        enrollment.setCompletedChapters(1);
        enrollment.setTotalChapters(3);
        Page<LearningEnrollment> page = new Page<>(1, 10);
        page.setRecords(List.of(enrollment));
        page.setTotal(1);
        when(enrollmentMapper.selectPage(any(), any())).thenReturn(page);
        when(userQueryService.nicknamesOf(any())).thenReturn(Map.of(100L, "Alice"));
        when(chapterProgressMapper.selectChapterAggregates(any(Long.class), any(), any()))
                .thenReturn(List.of(Map.of("userId", 100L, "completedChapters", 1, "progressSum", 120)));

        var result = service.students(1L, "ALL", 1, 10);

        assertThat(result.records()).hasSize(1);
        assertThat(result.records().get(0).nickname()).isEqualTo("Alice");
        assertThat(result.records().get(0).progressPercent()).isEqualTo(40);
        assertThat(result.records().get(0).completedChapters()).isEqualTo(1);
        assertThat(result.records().get(0).totalChapters()).isEqualTo(3);
        assertThat(result.records().get(0).status()).isEqualTo("IN_PROGRESS");
        assertThat(result.total()).isEqualTo(1);
    }

    @Test
    void invalidStatusShouldReturnParamInvalid1001() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 10L, 3));

        assertThatThrownBy(() -> service.students(1L, "FOO", 1, 10))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    @Test
    void otherTeacherShouldNotReadStudentProgress() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 99L, 3));

        assertThatThrownBy(() -> service.students(1L, "ALL", 1, 10))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    void completedEnrollmentShouldKeepCompletedStatusAndFullProgress() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 10L, 4));
        LearningEnrollment enrollment = new LearningEnrollment();
        enrollment.setUserId(100L);
        enrollment.setStatus(LearningStatus.COMPLETED);
        Page<LearningEnrollment> page = new Page<>(1, 10);
        page.setRecords(List.of(enrollment));
        page.setTotal(1);
        when(enrollmentMapper.selectPage(any(), any())).thenReturn(page);
        when(userQueryService.nicknamesOf(any())).thenReturn(Map.of(100L, "Alice"));
        when(chapterProgressMapper.selectChapterAggregates(any(Long.class), any(), any()))
                .thenReturn(List.of(Map.of("userId", 100L, "completedChapters", 3, "progressSum", 300)));

        var result = service.students(1L, "ALL", 1, 10);

        assertThat(result.records().get(0).status()).isEqualTo("COMPLETED");
        assertThat(result.records().get(0).progressPercent()).isEqualTo(100);
        assertThat(result.records().get(0).completedChapters()).isEqualTo(3);
        assertThat(result.records().get(0).totalChapters()).isEqualTo(4);
    }

    @Test
    void softDeletedChaptersShouldNotDeriveCompletedStatus() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 10L, 1));
        LearningEnrollment enrollment = new LearningEnrollment();
        enrollment.setUserId(100L);
        enrollment.setStatus(LearningStatus.IN_PROGRESS);
        Page<LearningEnrollment> page = new Page<>(1, 10);
        page.setRecords(List.of(enrollment));
        page.setTotal(1);
        when(enrollmentMapper.selectPage(any(), any())).thenReturn(page);
        when(userQueryService.nicknamesOf(any())).thenReturn(Map.of(100L, "Alice"));
        // 仅剩 1 个章节且该章节已完成：仍不得在统计/读路径推导为 COMPLETED
        when(chapterProgressMapper.selectChapterAggregates(any(Long.class), any(), any()))
                .thenReturn(List.of(Map.of("userId", 100L, "completedChapters", 1, "progressSum", 100)));

        var result = service.students(1L, "ALL", 1, 10);

        assertThat(result.records().get(0).status()).isEqualTo("IN_PROGRESS");
        assertThat(result.records().get(0).progressPercent()).isEqualTo(100);
        assertThat(result.records().get(0).completedChapters()).isEqualTo(1);
        assertThat(result.records().get(0).totalChapters()).isEqualTo(1);
    }

    private CourseLearningInfo course(long courseId, long teacherId, int chapterCount) {
        List<CourseLearningInfo.ChapterInfo> chapters = new java.util.ArrayList<>();
        for (int index = 1; index <= chapterCount; index++) {
            chapters.add(new CourseLearningInfo.ChapterInfo(1000L + index, "章节" + index, index, null, false));
        }
        return new CourseLearningInfo(courseId, "课程", null, "ON_SHELF", 0, teacherId, List.of(), chapters);
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }
}
