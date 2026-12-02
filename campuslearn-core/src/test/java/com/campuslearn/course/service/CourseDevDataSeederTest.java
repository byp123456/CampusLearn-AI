package com.campuslearn.course.service;

import com.campuslearn.common.enums.CourseStatus;
import com.campuslearn.course.entity.Course;
import com.campuslearn.course.entity.CourseChapter;
import com.campuslearn.course.mapper.CourseChapterMapper;
import com.campuslearn.course.mapper.CourseMapper;
import com.campuslearn.user.api.UserQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseDevDataSeederTest {

    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseChapterMapper chapterMapper;
    @Mock
    private UserQueryService userQueryService;

    private CourseDevDataSeeder seeder;

    @BeforeEach
    void setUp() {
        seeder = new CourseDevDataSeeder(courseMapper, chapterMapper, userQueryService);
    }

    @Test
    void shouldSeedSixCoursesWithChaptersWhenTableEmpty() {
        when(courseMapper.selectCount(null)).thenReturn(0L);
        when(userQueryService.userIdByUsername("teacher_dev")).thenReturn(Optional.of(10L));
        AtomicLong idGenerator = new AtomicLong(1);
        when(courseMapper.insert(any(Course.class))).thenAnswer(invocation -> {
            invocation.<Course>getArgument(0).setId(idGenerator.getAndIncrement());
            return 1;
        });

        seeder.run(null);

        ArgumentCaptor<Course> courseCaptor = ArgumentCaptor.forClass(Course.class);
        verify(courseMapper, times(6)).insert(courseCaptor.capture());
        List<Course> courses = courseCaptor.getAllValues();
        assertThat(courses).allSatisfy(course -> {
            assertThat(course.getStatus()).isEqualTo(CourseStatus.ON_SHELF);
            assertThat(course.getTeacherId()).isEqualTo(10L);
            // MAJ-05：种子学生人数必须为 0（V8 之后不得写静态演示人数，AC-T-07 干净库成立）
            assertThat(course.getStudentCount()).isZero();
            assertThat(course.getTags()).isNotEmpty();
        });
        assertThat(courses).extracting(Course::getTitle).doesNotHaveDuplicates();

        ArgumentCaptor<CourseChapter> chapterCaptor = ArgumentCaptor.forClass(CourseChapter.class);
        verify(chapterMapper, times(26)).insert(chapterCaptor.capture());
        assertThat(chapterCaptor.getAllValues()).allSatisfy(chapter ->
                assertThat(chapter.getCourseId()).isNotNull());
    }

    @Test
    void shouldSkipWhenCoursesAlreadyExist() {
        when(courseMapper.selectCount(null)).thenReturn(3L);

        seeder.run(null);

        verify(courseMapper, never()).insert(any(Course.class));
        verify(chapterMapper, never()).insert(any(CourseChapter.class));
    }

    @Test
    void shouldSkipWhenTeacherAccountMissing() {
        when(courseMapper.selectCount(null)).thenReturn(0L);
        when(userQueryService.userIdByUsername("teacher_dev")).thenReturn(Optional.empty());

        seeder.run(null);

        verify(courseMapper, never()).insert(any(Course.class));
    }
}
