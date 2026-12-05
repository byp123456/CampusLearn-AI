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
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M1.8 教师学习管理接口 MockMvc 契约测试（BLK-05，Implements.md §16）：
 * 8 条新增/强化路径各覆盖「正常 + 参数错误 + 权限错误」。
 *
 * <p>关闭 test profile 的 permitAll 链（`app.test.security.permit-all=false`），
 * 通过 Mock 的 {@link SessionTokenService} 提供 Bearer token，覆盖真实安全链。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        "app.learning.progress.min-flush-seconds=0",
        "app.learning.profile-replay-initial-ms=3600000"
})
class TeacherLearningApiContractTest {

    private static final String TEACHER_TOKEN = "tl-teacher-token";
    private static final String OTHER_TEACHER_TOKEN = "tl-other-teacher-token";
    private static final String STUDENT_TOKEN = "tl-student-token";

    /**
     * G4-01：本测试用户名统一前缀（M4 T4.9）。MySQL LIKE 中 {@code \_} 表示字面下划线，
     * 前后置清理只作用于本测试数据（含历史残留），不触碰其它契约测试的数据。
     */
    private static final String TL_USERNAME_LIKE = "tl\\_%";

    /** 依赖 user_id 的表（无外键，按顺序清理即可；顺序从明细到主档）。 */
    private static final java.util.List<String> USER_OWNED_TABLES = java.util.List.of(
            "learning_records", "learning_signals", "learning_chapter_progress",
            "learning_enrollments", "user_learning_profiles", "orders", "idempotency_records");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private RateLimitService rateLimitService;

    private long teacherId;
    private long otherTeacherId;
    private long studentId;
    private long courseId;
    private long otherCourseId;
    private long chapter1Id;
    private long chapter2Id;

    @BeforeEach
    void setUp() {
        cleanupOwnTestData();
        // G4-01 修复（M4 T4.9）：用户名后缀改用 UUID（原 System.nanoTime() 末 8 位会与历史残留撞唯一键），
        // 并保证 users.username VARCHAR(32) 内（tl_teacher_ 11 + 10 位 hex = 21）。
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        teacherId = insertUser("tl_teacher_" + suffix, "TEACHER");
        otherTeacherId = insertUser("tl_teacher2_" + suffix, "TEACHER");
        studentId = insertUser("tl_student_" + suffix, "STUDENT");
        courseId = insertCourse("契约章节课程_" + suffix, teacherId, 0);
        otherCourseId = insertCourse("契约他人课程_" + suffix, otherTeacherId, 0);
        chapter1Id = insertChapter(courseId, "第一章", 1);
        chapter2Id = insertChapter(courseId, "第二章", 2);
        when(sessionTokenService.getSession(TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(teacherId, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(OTHER_TEACHER_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(otherTeacherId, "TEACHER", "ACTIVE")));
        when(sessionTokenService.getSession(STUDENT_TOKEN))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
    }

    @AfterEach
    void tearDown() {
        cleanupOwnTestData();
    }

    /**
     * 清理本测试创建（或历史残留）的 {@code tl_*} 用户及其数据，保证真实 MySQL 测试库可重复运行
     * （G4-01 / M4 T4.9：`users.uk_users_username` 不再被历史残留撞键）。
     */
    private void cleanupOwnTestData() {
        for (String table : USER_OWNED_TABLES) {
            jdbcTemplate.update("DELETE FROM " + table
                    + " WHERE user_id IN (SELECT id FROM users WHERE username LIKE ?)", TL_USERNAME_LIKE);
        }
        jdbcTemplate.update("DELETE FROM course_chapters WHERE course_id IN "
                + "(SELECT id FROM courses WHERE teacher_id IN "
                + "(SELECT id FROM users WHERE username LIKE ?))", TL_USERNAME_LIKE);
        jdbcTemplate.update("DELETE FROM courses WHERE teacher_id IN "
                + "(SELECT id FROM users WHERE username LIKE ?)", TL_USERNAME_LIKE);
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE ?", TL_USERNAME_LIKE);
    }

    // ------------------------------------------------------------------
    // 1. GET /courses/{id}/chapters/manage
    // ------------------------------------------------------------------

    @Test
    void manageChaptersShouldReturnListForOwnerTeacher() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/chapters/manage")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].title").value("第一章"));
    }

    @Test
    void manageChaptersShouldReturn403ForStudent() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/chapters/manage")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void manageChaptersShouldReturn403ForOtherTeacher() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/chapters/manage")
                        .header("Authorization", "Bearer " + OTHER_TEACHER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void manageChaptersShouldReturn400ForInvalidParam() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/chapters/manage")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .param("includeDeleted", "not-a-boolean"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    // ------------------------------------------------------------------
    // 2. POST /courses/{id}/chapters
    // ------------------------------------------------------------------

    @Test
    void createChapterShouldReturn200ForOwnerTeacher() throws Exception {
        mockMvc.perform(post("/api/v1/courses/" + courseId + "/chapters")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"新章节\",\"freePreview\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.title").value("新章节"))
                .andExpect(jsonPath("$.data.sortOrder").value(3));
    }

    @Test
    void createChapterShouldReturn400WhenTitleMissing() throws Exception {
        mockMvc.perform(post("/api/v1/courses/" + courseId + "/chapters")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"freePreview\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void createChapterShouldReturn400ForInvalidVideoUrl() throws Exception {
        String tooLong = "https://cdn.example.com/" + "a".repeat(1024) + ".mp4";
        mockMvc.perform(post("/api/v1/courses/" + courseId + "/chapters")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"超长视频地址\",\"videoUrl\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));

        mockMvc.perform(post("/api/v1/courses/" + courseId + "/chapters")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"非 http 地址\",\"videoUrl\":\"ftp://cdn/x.mp4\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void createChapterShouldReturn403ForStudent() throws Exception {
        mockMvc.perform(post("/api/v1/courses/" + courseId + "/chapters")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"越权章节\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    // ------------------------------------------------------------------
    // 3. PUT /courses/{id}/chapters/{chapterId}
    // ------------------------------------------------------------------

    @Test
    void updateChapterShouldReturn200ForOwnerTeacher() throws Exception {
        mockMvc.perform(put("/api/v1/courses/" + courseId + "/chapters/" + chapter1Id)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"第一章（更新）\",\"videoUrl\":\"https://cdn/v.mp4\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("第一章（更新）"))
                .andExpect(jsonPath("$.data.videoUrl").value("https://cdn/v.mp4"));
    }

    @Test
    void updateChapterShouldReturn400ForInvalidTitle() throws Exception {
        String longTitle = "标".repeat(129);
        mockMvc.perform(put("/api/v1/courses/" + courseId + "/chapters/" + chapter1Id)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + longTitle + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void updateChapterShouldReturn403ForOtherTeacher() throws Exception {
        mockMvc.perform(put("/api/v1/courses/" + courseId + "/chapters/" + chapter1Id)
                        .header("Authorization", "Bearer " + OTHER_TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"越权更新\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    // ------------------------------------------------------------------
    // 4. PATCH /courses/{id}/chapters/order
    // ------------------------------------------------------------------

    @Test
    void reorderChaptersShouldReturn200ForOwnerTeacher() throws Exception {
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/chapters/order")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chapterIds\":[" + chapter2Id + "," + chapter1Id + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/v1/courses/" + courseId + "/chapters/manage")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].chapterId").value(chapter2Id));
    }

    @Test
    void reorderChaptersShouldReturn400ForDuplicateIds() throws Exception {
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/chapters/order")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chapterIds\":[" + chapter1Id + "," + chapter1Id + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void reorderChaptersShouldReturn400ForMismatchedIds() throws Exception {
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/chapters/order")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chapterIds\":[" + chapter1Id + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void reorderChaptersShouldReturn400ForOverLimitIds() throws Exception {
        StringBuilder body = new StringBuilder("{\"chapterIds\":[");
        for (int index = 0; index < 201; index++) {
            body.append(index == 0 ? "" : ",").append(courseId * 1000L + index);
        }
        body.append("]}");
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/chapters/order")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void reorderChaptersShouldReturn403ForStudent() throws Exception {
        mockMvc.perform(patch("/api/v1/courses/" + courseId + "/chapters/order")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chapterIds\":[" + chapter1Id + "," + chapter2Id + "]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    // ------------------------------------------------------------------
    // 5. DELETE /courses/{id}/chapters/{chapterId}
    // ------------------------------------------------------------------

    @Test
    void deleteChapterShouldReturn200ForOwnerTeacherWithoutLearners() throws Exception {
        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/chapters/" + chapter2Id)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void deleteChapterShouldReturn404ForMissingChapter() throws Exception {
        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/chapters/999999")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    void deleteChapterWithLearnersShouldReturn422WithoutForce() throws Exception {
        jdbcTemplate.update("INSERT INTO learning_enrollments "
                        + "(user_id, course_id, entitlement_source, total_chapters, completed_chapters, "
                        + "progress_sum, progress_percent, status) VALUES (?,?, 'FREE', 2, 0, 0, 0, 'NOT_STARTED')",
                studentId, courseId);
        jdbcTemplate.update("UPDATE courses SET student_count = 1 WHERE id = ?", courseId);

        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/chapters/" + chapter2Id)
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(5001));
    }

    @Test
    void deleteChapterShouldReturn403ForStudent() throws Exception {
        mockMvc.perform(delete("/api/v1/courses/" + courseId + "/chapters/" + chapter2Id)
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    // ------------------------------------------------------------------
    // 6. GET /courses/{id}/sales/stats
    // ------------------------------------------------------------------

    @Test
    void salesStatsShouldReturn200ForOwnerTeacher() throws Exception {
        oldPaidOrder(courseId, 9900);
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/sales/stats")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(courseId))
                .andExpect(jsonPath("$.data.paidOrderCount").value(1))
                .andExpect(jsonPath("$.data.paidAmountCent").value(9900))
                .andExpect(jsonPath("$.data.refundedOrderCount").value(0));
    }

    @Test
    void salesStatsShouldReturn400ForInvalidCourseId() throws Exception {
        mockMvc.perform(get("/api/v1/courses/not-a-number/sales/stats")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void salesStatsShouldReturn403ForStudent() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/sales/stats")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void salesStatsShouldReturn403ForOtherTeacher() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/sales/stats")
                        .header("Authorization", "Bearer " + OTHER_TEACHER_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    // ------------------------------------------------------------------
    // 7. GET /courses/{id}/learning/students
    // ------------------------------------------------------------------

    @Test
    void studentsShouldReturn200ForOwnerTeacher() throws Exception {
        jdbcTemplate.update("INSERT INTO learning_enrollments "
                        + "(user_id, course_id, entitlement_source, total_chapters, completed_chapters, "
                        + "progress_sum, progress_percent, status) VALUES (?,?, 'FREE', 2, 0, 0, 0, 'NOT_STARTED')",
                studentId, courseId);

        mockMvc.perform(get("/api/v1/courses/" + courseId + "/learning/students")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].userId").value(studentId))
                .andExpect(jsonPath("$.data.records[0].totalChapters").value(2));
    }

    @Test
    void studentsShouldReturn400ForInvalidStatus() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/learning/students")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .param("status", "FOO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void studentsShouldReturn400ForInvalidPageSize() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/learning/students")
                        .header("Authorization", "Bearer " + TEACHER_TOKEN)
                        .param("pageSize", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void studentsShouldReturn403ForStudent() throws Exception {
        mockMvc.perform(get("/api/v1/courses/" + courseId + "/learning/students")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2002));
    }

    // ------------------------------------------------------------------
    // 8. GET /learning/courses/{id}/documents
    // ------------------------------------------------------------------

    @Test
    void learningDocumentsShouldReturn200AfterEnroll() throws Exception {
        mockMvc.perform(post("/api/v1/learning/courses/" + courseId + "/enroll")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/learning/courses/" + courseId + "/documents")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void learningDocumentsShouldReturn3003WhenNotEnrolled() throws Exception {
        mockMvc.perform(get("/api/v1/learning/courses/" + courseId + "/documents")
                        .header("Authorization", "Bearer " + STUDENT_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(3003));
    }

    @Test
    void learningDocumentsShouldReturn401ForAnonymous() throws Exception {
        mockMvc.perform(get("/api/v1/learning/courses/" + courseId + "/documents"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    private void oldPaidOrder(long courseId, int amountCent) {
        jdbcTemplate.update("INSERT INTO orders (order_no,user_id,course_id,course_snapshot,amount_cent,status,expire_at,paid_at,version) "
                        + "VALUES (?,?,?,?,?, 'PAID', NOW(), NOW(), 0)",
                "CT" + UUID.randomUUID().toString().replace("-", "").substring(0, 18),
                studentId, courseId, "{\"title\":\"contract\",\"priceCent\":" + amountCent + "}", amountCent);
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

    private long insertCourse(String title, long teacherId, int priceCent) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,?,0,'ON_SHELF',?,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "契约测试课程");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
            statement.setInt(6, priceCent);
            statement.setLong(7, teacherId);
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
