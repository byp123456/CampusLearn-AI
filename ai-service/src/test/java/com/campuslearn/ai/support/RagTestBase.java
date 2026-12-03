package com.campuslearn.ai.support;

import com.campuslearn.ai.resilience.AiResilience;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * T2.5 检索集成测试基座：真实 PG test 库（Flyway V1+V2+V3）+ 确定性 Fake EmbeddingModel
 * （禁止外网、禁止 H2；RED-05）。
 *
 * <p>每个用例前后清理 {@code rag_chunks/rag_documents/rag_course_status/faq_entries}、
 * 重置 Fake embedding 的失败开关/计数，并重置 T2.8 embedding 熔断器（避免跨用例状态泄漏），保证用例相互独立。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(FakeEmbeddingTestConfig.class)
public abstract class RagTestBase {

    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected TestEmbeddingModel embeddingModel;
    @Autowired
    protected AiResilience aiResilience;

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
        aiResilience.reset();
    }

    protected long countRows(String sql, Object... args) {
        Long count = jdbcTemplate.queryForObject(sql, Long.class, args);
        return count == null ? 0 : count;
    }
}
