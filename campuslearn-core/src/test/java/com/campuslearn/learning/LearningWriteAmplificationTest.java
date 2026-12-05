package com.campuslearn.learning;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.ratelimit.RateLimitService;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.learning.dto.LearningProgressRequest;
import com.campuslearn.learning.mapper.LearningRecordMapper;
import com.campuslearn.learning.service.LearningService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.sql.PreparedStatement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 写放大治理（AC-L-07）：30s 合并窗口内相同状态的心跳不落库。
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "app.learning.progress.min-flush-seconds=30")
class LearningWriteAmplificationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private LearningService learningService;
    @Autowired
    private LearningRecordMapper recordMapper;

    @MockBean
    private RateLimitService rateLimitService;

    private long userId;
    private long courseId;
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
        userId = insertUser("heartbeat_" + suffix);
        courseId = insertCourse("心跳课程_" + suffix);
        chapterId = insertChapter(courseId);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserPrincipal(userId, Role.STUDENT), "token", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void repeatedSameProgressWithinWindowShouldNotWriteAgain() {
        learningService.enroll(courseId);
        learningService.reportProgress(courseId, chapterId, request(10, 5));
        Long firstCount = recordMapper.selectCount(null);

        // 30s 窗口内重复相同状态心跳：不写库
        learningService.reportProgress(courseId, chapterId, request(10, 6));
        learningService.reportProgress(courseId, chapterId, request(10, 7));

        Long secondCount = recordMapper.selectCount(null);
        assertThat(secondCount).isEqualTo(firstCount);

        // 进度变化则必须落库
        learningService.reportProgress(courseId, chapterId, request(50, 8));
        assertThat(recordMapper.selectCount(null)).isEqualTo(firstCount + 1);
    }

    private LearningProgressRequest request(int percent, int position) {
        return new LearningProgressRequest(percent, position, 5, null, null);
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

    private long insertCourse(String title) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,category,major,difficulty,price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,0,0,'ON_SHELF',1,0)", new String[]{"id"});
            statement.setString(1, title);
            statement.setString(2, "测试");
            statement.setString(3, "backend");
            statement.setString(4, "软件工程");
            statement.setString(5, "BEGINNER");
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
            statement.setString(2, "心跳章节");
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}

