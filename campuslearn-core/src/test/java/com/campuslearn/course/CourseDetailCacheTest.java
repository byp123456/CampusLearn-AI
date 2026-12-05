package com.campuslearn.course;

import com.campuslearn.config.TestCourseCacheConfig;
import com.campuslearn.course.cache.CourseCache;
import com.campuslearn.course.dto.ChapterCreateRequest;
import com.campuslearn.course.service.CourseChapterService;
import com.campuslearn.course.service.CourseQueryService;
import com.campuslearn.course.vo.CourseDetailVO;
import com.campuslearn.learning.service.LearningService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.time.LocalDateTime;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BLK-03 缓存失效集成测试（真实 MySQL + 可观测内存缓存实现）：
 *
 * <p>预热课程详情 → 章节写操作 / 开通学习（student_count +1）→ 立即重新 GET 详情，
 * 断言章节列表与学习人数已更新（不会读到 300s 旧缓存）。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestCourseCacheConfig.class)
class CourseDetailCacheTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private CourseQueryService courseQueryService;
    @Autowired
    private CourseChapterService courseChapterService;
    @Autowired
    private LearningService learningService;
    @Autowired
    private TestCourseCacheConfig.TestCourseCache courseCache;

    private long teacherId;
    private long studentId;
    private long courseId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM learning_signals");
        jdbcTemplate.update("DELETE FROM learning_chapter_progress");
        jdbcTemplate.update("DELETE FROM learning_enrollments");
        jdbcTemplate.update("DELETE FROM user_learning_profiles");
        courseCache.clear();
        // G4-01（M4 T4.9）：UUID 唯一后缀，避免 System.nanoTime() 末位撞 users.uk_users_username
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        teacherId = insertUser("cache_teacher_" + suffix, "TEACHER");
        studentId = insertUser("cache_student_" + suffix, "STUDENT");
        courseId = insertCourse("缓存一致性课程_" + suffix, teacherId);
        insertChapter(courseId, "第一章", 1);
        insertPaidOrder(studentId, courseId, "CACHE" + suffix);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void chapterCreateShouldInvalidateCachedDetailImmediately() {
        CourseDetailVO before = courseQueryService.detail(courseId);
        assertThat(before.chapters()).hasSize(1);
        assertThat(courseCache.putCount()).isPositive();
        assertThat(courseCache.contains(courseId)).isTrue();

        authenticate(teacherId, "TEACHER");
        courseChapterService.create(courseId, new ChapterCreateRequest("第二章", null, null, true));

        assertThat(courseCache.evictCount()).isPositive();
        CourseDetailVO after = courseQueryService.detail(courseId);
        assertThat(after.chapters()).hasSize(2);
        assertThat(after.chapters()).extracting(chapter -> chapter.title())
                .contains("第二章");
    }

    @Test
    void studentCountIncrementShouldInvalidateCachedDetailImmediately() {
        CourseDetailVO before = courseQueryService.detail(courseId);
        assertThat(before.studentCount()).isZero();

        authenticate(studentId, "STUDENT");
        learningService.enroll(courseId);

        Integer dbCount = jdbcTemplate.queryForObject(
                "SELECT student_count FROM courses WHERE id = ?", Integer.class, courseId);
        assertThat(dbCount).isEqualTo(1);
        CourseDetailVO after = courseQueryService.detail(courseId);
        assertThat(after.studentCount()).isEqualTo(1);
    }

    @Test
    void chapterDeleteShouldInvalidateCachedDetailImmediately() {
        courseQueryService.detail(courseId);
        long secondChapterId = insertChapter(courseId, "待删除章节", 2);
        courseCache.clear();
        assertThat(courseQueryService.detail(courseId).chapters()).hasSize(2);

        authenticate(teacherId, "TEACHER");
        courseChapterService.delete(courseId, secondChapterId, true);

        assertThat(courseQueryService.detail(courseId).chapters()).hasSize(1);
    }

    private void authenticate(long userId, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new com.campuslearn.common.security.UserPrincipal(userId,
                        com.campuslearn.common.enums.Role.valueOf(role)), "token", List.of()));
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
                            + "VALUES (?,?,?,?,?,9900,0,'ON_SHELF',?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "缓存测试课程");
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

    private void insertPaidOrder(long userId, long courseId, String orderNo) {
        jdbcTemplate.update("INSERT INTO orders (order_no,user_id,course_id,course_snapshot,amount_cent,status,expire_at,paid_at,version) "
                        + "VALUES (?,?,?,?,?, 'PAID', NOW(), NOW(), 0)",
                orderNo, userId, courseId, "{\"title\":\"cache\",\"priceCent\":9900}", 9900);
    }
}
