package com.campuslearn.course.service;

import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.mapper.CourseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学习人数递增单元测试（BLK-03）：先写 DB，再在事务提交后失效课程详情缓存。
 */
@ExtendWith(MockitoExtension.class)
class CourseStatsServiceImplTest {

    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseCache courseCache;

    private CourseStatsServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CourseStatsServiceImpl(courseMapper, courseCache);
    }

    @Test
    void incrementStudentCountShouldUpdateDbAndEvictDetailCache() {
        when(courseMapper.incrementStudentCount(9L)).thenReturn(1);

        service.incrementStudentCount(9L);

        verify(courseMapper).incrementStudentCount(9L);
        verify(courseCache).evictDetail(9L);
    }
}
