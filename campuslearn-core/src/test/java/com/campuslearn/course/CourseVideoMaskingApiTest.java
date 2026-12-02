package com.campuslearn.course;

import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.campuslearn.config.TestCourseCacheConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.PreparedStatement;
import java.util.Optional;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MAJ-08/D-L-18 视频直链裁剪端到端测试（MockMvc + 真实 MySQL + 可观测内存缓存）：
 *
 * <p>① 公开 {@code GET /courses/{id}}：游客/学生/非本人教师看不到非试看章节 videoUrl，
 * 免费试看章节保留；教师本人/ADMIN 全量；<br>
 * ② 缓存命中不泄露：管理视角先写入完整缓存，游客随后读取仍被裁剪；<br>
 * ③ 已开通学生通过 {@code GET /learning/courses/{id}} 获取全量 videoUrl。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        "app.learning.progress.min-flush-seconds=0",
        "app.learning.profile-replay-initial-ms=3600000"
})
@Import(TestCourseCacheConfig.class)
class CourseVideoMaskingApiTest {

    private static final String TEACHER_TOKEN = "mask-teacher-token";
    private static final String OTHER_TEACHER_TOKEN = "mask-other-teacher-token";
    private static final String STUDENT_TOKEN = "mask-student-token";
    private static final String ADMIN_TOKEN = "mask-admin-token";

    private static final String FREE_URL = "https://cdn.example.com/free-preview.mp4";
    private static final String PAID_URL = "https://cdn.example.com/paid-chapter.mp4";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TestCourseCacheConfig.TestCourseCache courseCache;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private RateLimitService rateLimitService;

    private long teacherId;
    private long otherTeacherId;
    private long studentId;
    private long adminId;
    private long courseId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM learning_signals");
        jdbcTemplate.update("DELETE FROM learning_chapter_progress");
        jdbcTemplate.update("DELETE FROM learning_enrollments");
        jdbcTemplate.update("DELETE FROM user_learning_profiles");
        courseCache.clear();
        String suffix = String.valueOf(System.nanoTime());
        teacherId = insertUser("mask_teacher_" + suffix.substring(suffix.length() - 8), "TEACHER");
        otherTeacherId = insertUser("mask_teacher2_" + suffix.substring(suffix.length() - 8), "TEACHER");
        studentId = insertUser("mask_student_" + suffix.substring(suffix.length() - 8), "STUDENT");
        adminId = insertUser("mask_admin_" + suffix.substring(suffix.length() - 8), "ADMIN");
        courseId = insertCourse("视频裁剪课程_" + suffix, teacherId);
        insertChapter(courseId, "试看章节", 1, FREE_URL, true);
        insertChapter(courseId, "付费章节", 2, PAID_URL, false);
        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(OTHER_TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(otherTeacherId, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(STUDENT_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
        when(sessionTokenService.getSession(ADMIN_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(adminId, "ADMIN", "ACTIVE")));
    }

    @Test
    void guestShouldSeePreviewUrlButNotPaidUrl() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[0].videoUrl").value(FREE_URL))
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(nullValue()));
    }

    @Test
    void ownerTeacherShouldSeeAllVideoUrls() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[0].videoUrl").value(FREE_URL))
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(PAID_URL));
    }

    @Test
    void adminShouldSeeAllVideoUrls() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId)
                        .header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(PAID_URL));
    }

    @Test
    void otherTeacherAndStudentShouldNotSeePaidUrl() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId)
                        .header("Authorization", "Bearer " + OTHER_TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(nullValue()));

        mockMvc.perform(get("/api/v1/courses/" + courseId)
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[0].videoUrl").value(FREE_URL))
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(nullValue()));
    }

    @Test
    void cacheHitShouldNotLeakPaidVideoUrlToGuest() throws Exception {
        // 管理视角先读：缓存写入完整快照
        mockMvc.perform(get("/api/v1/courses/" + courseId)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(PAID_URL));
        org.assertj.core.api.Assertions.assertThat(courseCache.contains(courseId)).isTrue();

        // 游客命中同一缓存：仍必须被裁剪
        mockMvc.perform(get("/api/v1/courses/" + courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[0].videoUrl").value(FREE_URL))
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(nullValue()));
    }

    @Test
    void enrolledStudentShouldGetFullVideoUrlsFromLearningDetail() throws Exception {
        mockMvc.perform(post("/api/v1/learning/courses/" + courseId + "/enroll")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isOk());

        // 公开详情仍裁剪（权益内容不通过公开接口下发）
        mockMvc.perform(get("/api/v1/courses/" + courseId)
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(nullValue()));

        // 学习详情（权益校验后）返回全量 videoUrl
        mockMvc.perform(get("/api/v1/learning/courses/" + courseId)
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters[0].videoUrl").value(FREE_URL))
                .andExpect(jsonPath("$.data.chapters[1].videoUrl").value(PAID_URL));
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
            statement.setString(2, "视频裁剪测试课程");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setLong(6, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertChapter(long courseId, String title, int sortOrder, String videoUrl, boolean freePreview) {
        jdbcTemplate.update("INSERT INTO course_chapters (course_id,title,sort_order,video_url,free_preview,deleted) "
                        + "VALUES (?,?,?,?,?,0)",
                courseId, title, sortOrder, videoUrl, freePreview ? 1 : 0);
    }
}
