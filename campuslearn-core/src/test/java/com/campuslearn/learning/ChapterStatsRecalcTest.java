package com.campuslearn.learning;

import com.campuslearn.common.enums.LearningStatus;
import com.campuslearn.common.enums.Role;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.course.dto.ChapterCreateRequest;
import com.campuslearn.course.dto.ChapterUpdateRequest;
import com.campuslearn.course.service.CourseChapterService;
import com.campuslearn.learning.dto.LearningProgressRequest;
import com.campuslearn.learning.entity.LearningEnrollment;
import com.campuslearn.learning.mapper.LearningEnrollmentMapper;
import com.campuslearn.learning.service.LearningOverviewService;
import com.campuslearn.learning.service.LearningService;
import com.campuslearn.learning.vo.LearningCourseDetailVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MAJ-06/D-L-19：章节数变化 / 软删除后的学习档案统计口径集成测试（真实 MySQL）。
 *
 * <p>覆盖：<br>
 * ① 教师新增章节 → 学习档案/学生详情/教师学生进度页 total 一致；<br>
 * ② 软删除章节 → completedChapters ≤ totalChapters，且不会把非完成档案误置 COMPLETED（再次上报也不误完成）；<br>
 * ③ 已完成课程新增章节 → 保留 COMPLETED 不降级。
 */
@SpringBootTest
@ActiveProfiles("test")
class ChapterStatsRecalcTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private LearningService learningService;
    @Autowired
    private LearningOverviewService learningOverviewService;
    @Autowired
    private CourseChapterService courseChapterService;
    @Autowired
    private LearningEnrollmentMapper enrollmentMapper;

    private long teacherId;
    private long studentId;
    private long courseId;
    private long chapter1;
    private long chapter2;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM learning_signals");
        jdbcTemplate.update("DELETE FROM learning_chapter_progress");
        jdbcTemplate.update("DELETE FROM learning_enrollments");
        jdbcTemplate.update("DELETE FROM user_learning_profiles");
        // G4-01（M4 T4.9）：UUID 唯一后缀，避免 System.nanoTime() 末位撞 users.uk_users_username
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        teacherId = insertUser("recalc_teacher_" + suffix, "TEACHER");
        studentId = insertUser("recalc_student_" + suffix, "STUDENT");
        courseId = insertCourse("章节统计课程_" + suffix, teacherId);
        chapter1 = insertChapter(courseId, "第一章", 1);
        chapter2 = insertChapter(courseId, "第二章", 2);
        authenticate(studentId, Role.STUDENT);
        learningService.enroll(courseId);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void addedChapterShouldRecalculateEnrollmentAndReadModels() {
        assertThat(findEnrollment().getTotalChapters()).isEqualTo(2);

        authenticate(teacherId, Role.TEACHER);
        courseChapterService.create(courseId, new ChapterCreateRequest("第三章", null, null, false));

        LearningEnrollment enrollment = findEnrollment();
        assertThat(enrollment.getTotalChapters()).isEqualTo(3);
        assertThat(enrollment.getCompletedChapters()).isZero();

        authenticate(studentId, Role.STUDENT);
        LearningCourseDetailVO detail = learningService.detail(courseId);
        assertThat(detail.totalChapters()).isEqualTo(3);
        assertThat(detail.chapters()).hasSize(3);
        assertThat(detail.completedChapters()).isZero();

        authenticate(teacherId, Role.TEACHER);
        var students = learningOverviewService.students(courseId, "ALL", 1, 10);
        assertThat(students.records()).hasSize(1);
        assertThat(students.records().get(0).totalChapters()).isEqualTo(3);
        assertThat(students.records().get(0).completedChapters()).isZero();
    }

    @Test
    void softDeletedChapterShouldNotFalselyCompleteCourse() {
        // 学生仅完成第一章
        learningService.reportProgress(courseId, chapter1, progress(100));
        LearningEnrollment beforeDelete = findEnrollment();
        assertThat(beforeDelete.getCompletedChapters()).isEqualTo(1);
        assertThat(beforeDelete.getTotalChapters()).isEqualTo(2);
        assertThat(beforeDelete.getStatus()).isEqualTo(LearningStatus.IN_PROGRESS);

        // 教师软删除第二章（有学习者需 force）
        authenticate(teacherId, Role.TEACHER);
        courseChapterService.delete(courseId, chapter2, true);

        LearningEnrollment afterDelete = findEnrollment();
        assertThat(afterDelete.getTotalChapters()).isEqualTo(1);
        assertThat(afterDelete.getCompletedChapters()).isLessThanOrEqualTo(afterDelete.getTotalChapters());
        assertThat(afterDelete.getStatus()).isNotEqualTo(LearningStatus.COMPLETED);
        assertThat(afterDelete.getProgressPercent()).isEqualTo(100);

        // 学生再次上报已完成的章节：不得因「剩余章节都已完成」被动推导为 COMPLETED
        authenticate(studentId, Role.STUDENT);
        var report = learningService.reportProgress(courseId, chapter1, progress(100));
        assertThat(report.course().status()).isNotEqualTo("COMPLETED");
        assertThat(report.course().totalChapters()).isEqualTo(1);
        assertThat(report.course().completedChapters()).isEqualTo(1);

        LearningCourseDetailVO detail = learningService.detail(courseId);
        assertThat(detail.totalChapters()).isEqualTo(1);
        assertThat(detail.chapters()).hasSize(1);
        assertThat(detail.status()).isNotEqualTo("COMPLETED");
    }

    @Test
    void addingChapterAfterCompletionShouldKeepCompletedStatus() {
        learningService.reportProgress(courseId, chapter1, progress(100));
        learningService.reportProgress(courseId, chapter2, progress(100));
        LearningEnrollment completed = findEnrollment();
        assertThat(completed.getStatus()).isEqualTo(LearningStatus.COMPLETED);

        authenticate(teacherId, Role.TEACHER);
        courseChapterService.create(courseId, new ChapterCreateRequest("新增章节", null, null, false));

        LearningEnrollment afterAdd = findEnrollment();
        assertThat(afterAdd.getStatus()).isEqualTo(LearningStatus.COMPLETED);
        assertThat(afterAdd.getTotalChapters()).isEqualTo(3);
        assertThat(afterAdd.getProgressPercent()).isEqualTo(100);

        authenticate(studentId, Role.STUDENT);
        LearningCourseDetailVO detail = learningService.detail(courseId);
        assertThat(detail.status()).isEqualTo("COMPLETED");
        assertThat(detail.totalChapters()).isEqualTo(3);
        assertThat(detail.progressPercent()).isEqualTo(100);
    }

    @Test
    void chapterTitleUpdateShouldNotChangeStats() {
        learningService.reportProgress(courseId, chapter1, progress(100));
        int totalBefore = findEnrollment().getTotalChapters();

        authenticate(teacherId, Role.TEACHER);
        courseChapterService.update(courseId, chapter2,
                new ChapterUpdateRequest("第二章（重命名）", null, null, null));

        LearningEnrollment after = findEnrollment();
        assertThat(after.getTotalChapters()).isEqualTo(totalBefore);
        assertThat(after.getCompletedChapters()).isEqualTo(1);
        assertThat(after.getStatus()).isEqualTo(LearningStatus.IN_PROGRESS);
    }

    private LearningEnrollment findEnrollment() {
        return enrollmentMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<LearningEnrollment>()
                        .eq(LearningEnrollment::getUserId, studentId)
                        .eq(LearningEnrollment::getCourseId, courseId));
    }

    private LearningProgressRequest progress(int percent) {
        return new LearningProgressRequest(percent, null, null, null, null);
    }

    private void authenticate(long userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, role), "token", List.of()));
    }

    private long insertUser(String username, String role) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,status,version) "
                            + "VALUES (?,?,?,?,?,'ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
            statement.setString(5, role);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertCourse(String title, long teacherId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,0,0,'ON_SHELF',?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "章节统计测试课程");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setLong(6, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertChapter(long courseId, String title, int sortOrder) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO course_chapters (course_id,title,sort_order) VALUES (?,?,?)",
                    new String[]{"id"});
            statement.setLong(1, courseId);
            statement.setString(2, title);
            statement.setInt(3, sortOrder);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}
