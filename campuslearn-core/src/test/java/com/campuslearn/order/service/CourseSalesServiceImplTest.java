package com.campuslearn.order.service;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.api.CourseLearningInfo;
import com.campuslearn.course.api.CourseQueryApi;
import com.campuslearn.order.mapper.OrderMapper;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseSalesServiceImplTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private CourseQueryApi courseQueryApi;

    private CourseSalesServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CourseSalesServiceImpl(orderMapper, courseQueryApi);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(10L, Role.TEACHER), "token", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void teacherShouldReadOwnCourseSalesStats() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 10L));
        when(orderMapper.selectSalesStats(1L)).thenReturn(Map.of(
                "paidOrderCount", 3, "paidAmountCent", 29700, "refundedOrderCount", 1));

        var stats = service.stats(1L);

        assertThat(stats.paidOrderCount()).isEqualTo(3);
        assertThat(stats.paidAmountCent()).isEqualTo(29700);
        assertThat(stats.refundedOrderCount()).isEqualTo(1);
    }

    @Test
    void otherTeacherShouldBeForbidden() {
        when(courseQueryApi.learningCourse(1L)).thenReturn(course(1L, 99L));

        assertThatThrownBy(() -> service.stats(1L))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    private CourseLearningInfo course(long courseId, long teacherId) {
        return new CourseLearningInfo(courseId, "课程", null, "ON_SHELF", 9900, teacherId,
                List.of(), List.of());
    }
}
