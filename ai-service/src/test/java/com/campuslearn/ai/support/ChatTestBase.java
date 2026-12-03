package com.campuslearn.ai.support;

import com.campuslearn.ai.resilience.AiResilience;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.Set;

/**
 * T2.6 答疑编排集成测试基座：真实 PG test 库 + 真实 Redis（db1）+ Fake EmbeddingModel + Fake ChatModel
 * （禁止外网、禁止 H2；RED-05）。
 *
 * <p>T2.7/T2.8 扩展：每个用例前后重置熔断器（{@link AiResilience}）、清理低置信缓存
 * （{@code ai:lowconf:*}，避免 TTL 10min 缓存跨用例污染）与质量数据表。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({FakeEmbeddingTestConfig.class, FakeChatTestConfig.class})
public abstract class ChatTestBase {

    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected TestEmbeddingModel embeddingModel;
    @Autowired
    protected TestChatModel chatModel;
    @Autowired
    protected AiResilience aiResilience;
    @Autowired
    protected StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    void cleanBeforeEach() {
        cleanAndReset();
    }

    @AfterEach
    void cleanAfterEach() {
        cleanAndReset();
    }

    private void cleanAndReset() {
        RagDataFixtures.cleanRagTables(jdbcTemplate);
        embeddingModel.failAlways(false);
        embeddingModel.failWhenTextContains(null);
        embeddingModel.resetCounters();
        chatModel.reset();
        aiResilience.reset();
        evictLowConfidenceCache();
    }

    /** 清理 Redis 低置信缓存（测试隔离；不触达非 ai:lowconf:* key）。 */
    protected void evictLowConfidenceCache() {
        Set<String> keys = stringRedisTemplate.keys("ai:lowconf:*");
        if (keys != null && !keys.isEmpty()) {
            stringRedisTemplate.delete(keys);
        }
    }

    protected long countRows(String sql, Object... args) {
        Long count = jdbcTemplate.queryForObject(sql, Long.class, args);
        return count == null ? 0 : count;
    }
}
