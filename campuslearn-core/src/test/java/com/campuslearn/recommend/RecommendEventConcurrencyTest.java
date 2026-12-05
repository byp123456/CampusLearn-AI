package com.campuslearn.recommend;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.recommend.dto.RecommendEventItem;
import com.campuslearn.recommend.dto.RecommendEventsRequest;
import com.campuslearn.recommend.enums.RecommendEventType;
import com.campuslearn.recommend.enums.RecommendScene;
import com.campuslearn.recommend.service.RecommendEventService;
import com.campuslearn.recommend.vo.RecommendEventAckVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 埋点并发幂等集成测试（M3 T3.5 / AC-M3-05；真实 MySQL）。
 *
 * <p>并发提交同一 eventId：唯一索引 + INSERT IGNORE 保证只落 1 条，
 * accepted 总数=1、duplicated 总数=1，不抛异常。
 */
@SpringBootTest
@ActiveProfiles("test")
class RecommendEventConcurrencyTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RecommendEventService recommendEventService;

    private long userId;
    private String suffix;

    @BeforeEach
    void setUp() {
        // G4-01（M4 T4.9）：UUID 唯一后缀（原 nanoTime 末位可能撞 users.uk_users_username）
        suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbcTemplate.update("DELETE FROM recommend_events WHERE event_id LIKE 'm3rec-conc-%'");
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE 'm3rec_conc_%'");
        userId = insertUser("m3rec_conc_" + suffix);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM recommend_events WHERE event_id LIKE 'm3rec-conc-%'");
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE 'm3rec_conc_%'");
    }

    @Test
    @DisplayName("并发同一 eventId：只落 1 条，accepted 合计=1、duplicated 合计=1，无异常")
    void concurrentSameEventIdOnlyOneRow() throws Exception {
        String eventId = "m3rec-conc-" + suffix;
        RecommendEventsRequest request = new RecommendEventsRequest(List.of(
                new RecommendEventItem(eventId, 20001L, RecommendEventType.EXPOSURE,
                        RecommendScene.HOME, 1, null)));

        int threads = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<RecommendEventAckVO> acks = new ArrayList<>();
        try {
            List<java.util.concurrent.Future<RecommendEventAckVO>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(
                                    new UserPrincipal(userId, Role.STUDENT), null, List.of()));
                    try {
                        ready.countDown();
                        start.await(5, TimeUnit.SECONDS);
                        return recommendEventService.record(request);
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (var future : futures) {
                acks.add(future.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(acks).hasSize(threads);
        assertThat(acks).allSatisfy(ack -> assertThat(ack.ack()).isTrue());
        int accepted = acks.stream().mapToInt(RecommendEventAckVO::accepted).sum();
        int duplicated = acks.stream().mapToInt(RecommendEventAckVO::duplicated).sum();
        assertThat(accepted).as("并发同一 eventId 只允许 1 条落库").isEqualTo(1);
        assertThat(duplicated).isEqualTo(1);

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recommend_events WHERE event_id = ?", Integer.class, eventId);
        assertThat(rows).isEqualTo(1);
        String storedUserId = jdbcTemplate.queryForObject(
                "SELECT CAST(user_id AS CHAR) FROM recommend_events WHERE event_id = ?", String.class, eventId);
        assertThat(storedUserId).isEqualTo(String.valueOf(userId));
    }

    @Test
    @DisplayName("批内重复 eventId：只落 1 条（INSERT IGNORE 收敛）")
    void duplicatedWithinBatchOnlyOneRow() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new UserPrincipal(userId, Role.STUDENT), null, List.of()));
        try {
            String eventId = "m3rec-conc-batch-" + suffix;
            RecommendEventAckVO ack = recommendEventService.record(new RecommendEventsRequest(List.of(
                    new RecommendEventItem(eventId, 20001L, RecommendEventType.EXPOSURE,
                            RecommendScene.HOME, 1, null),
                    new RecommendEventItem(eventId, 20001L, RecommendEventType.CLICK,
                            RecommendScene.HOME, 2, null))));

            assertThat(ack.ack()).isTrue();
            assertThat(ack.accepted()).isEqualTo(1);
            assertThat(ack.duplicated()).isEqualTo(1);
            Integer rows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM recommend_events WHERE event_id = ?", Integer.class, eventId);
            assertThat(rows).isEqualTo(1);
        } finally {
            SecurityContextHolder.clearContext();
        }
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
}
