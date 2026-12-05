package com.campuslearn.contract;

import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.PreparedStatement;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 学习接口 MockMvc 契约测试（AC-L-14）：正常 / 参数错误 / 权限错误三例，覆盖真实安全链。
 *
 * <p>关闭 test profile 的 permitAll 链（`app.test.security.permit-all=false`），
 * 以 Mock 的 {@link SessionTokenService} 提供 Bearer token 会话，避免测试依赖 Redis。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        "app.learning.progress.min-flush-seconds=0",
        "app.learning.profile-replay-initial-ms=3600000"
})
class LearningApiContractTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private RateLimitService rateLimitService;

    private long studentId;
    private long teacherId;
    private long freeCourseId;
    private long chapterId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM learning_signals");
        jdbcTemplate.update("DELETE FROM learning_chapter_progress");
        jdbcTemplate.update("DELETE FROM learning_enrollments");
        jdbcTemplate.update("DELETE FROM user_learning_profiles");
        // G4-01（M4 T4.9）：UUID 唯一后缀，避免 System.nanoTime() 末位撞 users.uk_users_username
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        studentId = insertUser("cs_" + suffix);
        teacherId = insertUser("ct_" + suffix);
        freeCourseId = insertCourse("契约免费课_" + suffix, teacherId);
        chapterId = insertChapter(freeCourseId);
        when(sessionTokenService.getSession("student-token"))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
        when(sessionTokenService.getSession("teacher-token"))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
    }

    @AfterEach
    void tearDown() {
        // G4-01（M4 T4.9）：清理本测试用户的依赖数据、课程与用户，保证真实测试库可重复运行
        for (String table : java.util.List.of("learning_records", "learning_signals",
                "learning_chapter_progress", "learning_enrollments", "user_learning_profiles")) {
            jdbcTemplate.update("DELETE FROM " + table
                    + " WHERE user_id IN (SELECT id FROM users WHERE username LIKE 'cs\\_%' "
                    + "OR username LIKE 'ct\\_%')");
        }
        jdbcTemplate.update("DELETE FROM course_chapters WHERE course_id IN "
                + "(SELECT id FROM courses WHERE title LIKE '契约免费课\\_%')");
        jdbcTemplate.update("DELETE FROM courses WHERE title LIKE '契约免费课\\_%'");
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE 'cs\\_%' OR username LIKE 'ct\\_%'");
    }

    @Test
    void anonymousLearningListShouldReturn2001() throws Exception {
        mockMvc.perform(get("/api/v1/learning/courses"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void authenticatedLearningListShouldReturn200() throws Exception {
        mockMvc.perform(get("/api/v1/learning/courses")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records").isArray());
    }

    @Test
    void freeCourseEnrollShouldReturnFreeEntitlement() throws Exception {
        mockMvc.perform(post("/api/v1/learning/courses/" + freeCourseId + "/enroll")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entitlementSource").value("FREE"))
                .andExpect(jsonPath("$.data.totalChapters").value(1));

        mockMvc.perform(get("/api/v1/learning/courses/" + freeCourseId)
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapters.length()").value(1));
    }

    @Test
    void progressValidShouldReturn200AndInvalidShouldReturn1001() throws Exception {
        mockMvc.perform(post("/api/v1/learning/courses/" + freeCourseId + "/enroll")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/learning/courses/" + freeCourseId + "/chapters/" + chapterId + "/progress")
                        .header("Authorization", "Bearer student-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"progressPercent\":50,\"positionSec\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapter.progressPercent").value(50));

        mockMvc.perform(put("/api/v1/learning/courses/" + freeCourseId + "/chapters/" + chapterId + "/progress")
                        .header("Authorization", "Bearer student-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"progressPercent\":101}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void recordsAndContinueShouldReturn200() throws Exception {
        mockMvc.perform(post("/api/v1/learning/courses/" + freeCourseId + "/enroll")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/learning/courses/" + freeCourseId + "/chapters/" + chapterId + "/progress")
                        .header("Authorization", "Bearer student-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"progressPercent\":10}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/learning/courses/" + freeCourseId + "/records")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(get("/api/v1/learning/continue")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(freeCourseId));
    }

    @Test
    void overviewShouldRequireTeacherOrAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + freeCourseId + "/learning/overview")
                        .header("Authorization", "Bearer student-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));

        mockMvc.perform(get("/api/v1/courses/" + freeCourseId + "/learning/overview")
                        .header("Authorization", "Bearer teacher-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(freeCourseId));
    }

    private long insertUser(String username) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,status,version) "
                            + "VALUES (?,?,?,?, 'STUDENT','ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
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
            statement.setString(2, "测试");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setLong(6, teacherId);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private long insertChapter(long courseId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO course_chapters (course_id,title,sort_order) VALUES (?,?,1)",
                    new String[]{"id"});
            statement.setLong(1, courseId);
            statement.setString(2, "契约章节");
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}

