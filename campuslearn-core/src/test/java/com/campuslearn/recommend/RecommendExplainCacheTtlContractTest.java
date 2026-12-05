package com.campuslearn.recommend;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.RecommendRerankCommand;
import com.campuslearn.ai.dto.RecommendRerankResult;
import com.campuslearn.common.security.SessionInfo;
import com.campuslearn.common.security.SessionTokenService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 解释缓存 TTL 契约测试（G5 MAJ-01 修复 / D-M3-04 v1.5.2）：TTL 过期后重新 miss 并异步再生成。
 *
 * <p>独立 Spring 上下文（短 TTL=1s）验证真实 Redis TTL 生效：命中 → 过期 → suggest 重新异步生成。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.test.security.permit-all=false",
        "app.ai.recommend.async-budget-ms=1000",
        "app.ai.recommend.dedupe-seconds=1",
        "app.ai.recommend.explain-cache-ttl-seconds=1"
})
class RecommendExplainCacheTtlContractTest {

    private static final String TOKEN = "m3-rec-ttl-token";
    private static final String AUTH = "Bearer " + TOKEN;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @MockBean
    private SessionTokenService sessionTokenService;
    @MockBean
    private InternalAiClient internalAiClient;

    private long studentId;
    private long teacherId;
    private String suffix;

    @BeforeEach
    void setUp() {
        cleanUp();
        cleanExplainCache();
        // G4-01（M4 T4.9）：UUID 唯一后缀（原 nanoTime 末位可能撞 users.uk_users_username）
        suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        studentId = insertUser("m3ttl_stu_" + suffix);
        teacherId = insertUser("m3ttl_tea_" + suffix);
        insertCourse("M3TTL_Java课_" + suffix, "[\"java\"]", 9_900_000);
        insertCourse("M3TTL_Python课_" + suffix, "[\"python\"]", 9_800_000);
        insertCourse("M3TTL_Go课_" + suffix, "[\"go\"]", 9_700_000);
        when(sessionTokenService.getSession(TOKEN))
                .thenReturn(Optional.of(new SessionInfo(studentId, "STUDENT", "ACTIVE")));
        when(internalAiClient.recommendRerank(any())).thenAnswer(invocation -> {
            List<Long> ids = ((RecommendRerankCommand) invocation.getArgument(0)).candidates().stream()
                    .map(RecommendRerankCommand.Candidate::courseId).toList();
            Thread.sleep(100L);
            return new RecommendRerankResult(ids, "TTL 场景解释", false);
        });
    }

    @AfterEach
    void tearDown() {
        cleanUp();
        cleanExplainCache();
    }

    @Test
    @DisplayName("缓存 TTL：命中 explainAvailable=true → TTL(1s) 过期后重新 miss → 异步再生成后再次命中")
    void cacheExpiresAfterTtlAndRegenerates() throws Exception {
        JsonNode first = recommend();
        assertThat(first.path("explainAvailable").asBoolean()).isFalse();

        JsonNode cached = awaitExplain(3_000L);
        assertThat(cached.path("explainAvailable").asBoolean()).isTrue();
        assertThat(cached.path("explainText").asText()).isEqualTo("TTL 场景解释");

        Thread.sleep(1_400L); // 超过 TTL=1s
        JsonNode expired = recommend();
        assertThat(expired.path("explainAvailable").asBoolean())
                .as("TTL 过期后应重新 miss（异步尚未完成）")
                .isFalse();
        assertThat(expired.path("items").size()).isGreaterThan(0);

        JsonNode regenerated = awaitExplain(3_000L);
        assertThat(regenerated.path("explainAvailable").asBoolean()).isTrue();
    }

    // ------------------------------------------------------------------ helpers

    private JsonNode recommend() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/recommendations")
                        .header("Authorization", AUTH)
                        .param("scene", "HOME")
                        .param("limit", "3"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data");
    }

    private JsonNode awaitExplain(long timeoutMs) throws Exception {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        JsonNode last = recommend();
        while (!last.path("explainAvailable").asBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(100L);
            last = recommend();
        }
        return last;
    }

    private void cleanExplainCache() {
        Set<String> keys = stringRedisTemplate.keys("recommend:explain:*");
        if (keys != null && !keys.isEmpty()) {
            stringRedisTemplate.delete(keys);
        }
    }

    private void cleanUp() {
        jdbcTemplate.update("DELETE FROM learning_enrollments WHERE user_id "
                + "IN (SELECT id FROM users WHERE username LIKE 'm3ttl\\_%')");
        jdbcTemplate.update("DELETE FROM user_learning_profiles WHERE user_id "
                + "IN (SELECT id FROM users WHERE username LIKE 'm3ttl\\_%')");
        jdbcTemplate.update("DELETE FROM courses WHERE title LIKE 'M3TTL\\_%'");
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE 'm3ttl\\_%'");
    }

    private long insertUser(String username) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO users (username,email,password_hash,nickname,role,status,version) "
                            + "VALUES (?,?,?,?,'STUDENT','ACTIVE',0)", new String[]{"id"});
            statement.setString(1, username);
            statement.setString(2, username + "@test.local");
            statement.setString(3, "$2a$10$abcdefghijklmnopqrstuv");
            statement.setString(4, username);
            return statement;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    private void insertCourse(String title, String tagsJson, int studentCount) {
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO courses (title,description,cover_url,category,major,tags,difficulty,"
                            + "price_cent,student_count,status,teacher_id,version) "
                            + "VALUES (?,?,?,?,?,?, 'BEGINNER',0,?,'ON_SHELF',?,0)");
            statement.setString(1, title);
            statement.setString(2, "M3 解释缓存 TTL 契约测试");
            statement.setString(3, "https://example.com/cover.png");
            statement.setString(4, "backend");
            statement.setString(5, "软件工程");
            statement.setString(6, tagsJson);
            statement.setInt(7, studentCount);
            statement.setLong(8, teacherId);
            return statement;
        });
    }
}
