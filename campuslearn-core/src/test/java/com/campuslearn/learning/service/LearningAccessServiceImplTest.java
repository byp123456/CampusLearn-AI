package com.campuslearn.learning.service;

import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link LearningAccessServiceImpl} 单测（M2 T2.9）：AI 答疑可访问课程只读视图。
 *
 * <p>查询 SQL/排序由集成环境（AiChatApiContractTest 真实 MySQL 用于热门课程；本视图的 Mapper
 * 查询为 MyBatis-Plus 单表等值查询）覆盖；本单测聚焦映射/去重/空集契约。
 */
@ExtendWith(MockitoExtension.class)
class LearningAccessServiceImplTest {

    @Mock
    private LearningEnrollmentMapper enrollmentMapper;

    private LearningAccessServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new LearningAccessServiceImpl(enrollmentMapper);
    }

    @Test
    @DisplayName("按行序返回课程 ID，去重并过滤空 courseId（数据库查询不返回 null 的防御）")
    void shouldReturnCourseIdsInRowOrderWithoutDuplicates() {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(
                enrollment(30003L), enrollment(null), enrollment(30003L), enrollment(30001L)));

        List<Long> courseIds = service.accessibleCourseIds(7L, 10);

        assertThat(courseIds).containsExactly(30003L, 30001L);
        verify(enrollmentMapper).selectList(any());
    }

    @Test
    @DisplayName("用户无学习档案 → 空列表（上层据此返回 3003）")
    void shouldReturnEmptyWhenNoEnrollments() {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.accessibleCourseIds(7L, 10)).isEmpty();
    }

    @Test
    @DisplayName("Mapper 返回 null 时防御性返回空列表")
    void shouldReturnEmptyWhenMapperReturnsNull() {
        when(enrollmentMapper.selectList(any())).thenReturn(null);

        assertThat(service.accessibleCourseIds(7L, 10)).isEmpty();
    }

    @Test
    @DisplayName("limit 非法/超上限时不抛异常（内部收敛到 1..200）")
    void shouldClampLimitWithoutError() {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(enrollment(30001L)));

        assertThat(service.accessibleCourseIds(7L, 0)).containsExactly(30001L);
        assertThat(service.accessibleCourseIds(7L, 10_000)).containsExactly(30001L);
    }

    private static LearningEnrollment enrollment(Long courseId) {
        LearningEnrollment enrollment = new LearningEnrollment();
        enrollment.setUserId(7L);
        enrollment.setCourseId(courseId);
        return enrollment;
    }
}
