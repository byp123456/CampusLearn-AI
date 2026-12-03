package com.campuslearn.ai.chat.quality;

import com.campuslearn.ai.fallback.FallbackType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T2.7 {@code low_confidence_queries} JDBC 落库单测（SQL 参数逐列校验；
 * 真实 PG 落库字段由 {@link com.campuslearn.ai.chat.LowConfidenceQualityIntegrationTest} 覆盖）。
 */
class LowConfidenceQueryRepositoryTest {

    @Test
    @DisplayName("insert：7 列按契约顺序绑定（trace_id/user_id/course_id/query_hash/query_preview/top_similarity/fallback_type）")
    void insertBindsAllColumns() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        LowConfidenceQueryRepository repository = new LowConfidenceQueryRepository(jdbcTemplate);
        LowConfidenceQueryRecord record = new LowConfidenceQueryRecord(
                "trace-q-1", 10001L, 20001L, "a".repeat(64),
                "脱敏预览", new BigDecimal("0.1234"), FallbackType.FAQ);

        repository.insert(record);

        ArgumentCaptor<PreparedStatementSetter> setterCaptor =
                ArgumentCaptor.forClass(PreparedStatementSetter.class);
        verify(jdbcTemplate).update(eq(LowConfidenceQueryRepository.INSERT_SQL), setterCaptor.capture());
        PreparedStatement statement = mock(PreparedStatement.class);
        setterCaptor.getValue().setValues(statement);

        verify(statement).setString(1, "trace-q-1");
        verify(statement).setObject(2, 10001L, Types.BIGINT);
        verify(statement).setObject(3, 20001L, Types.BIGINT);
        verify(statement).setString(4, "a".repeat(64));
        verify(statement).setString(5, "脱敏预览");
        verify(statement).setBigDecimal(6, new BigDecimal("0.1234"));
        verify(statement).setString(7, "FAQ");
    }

    @Test
    @DisplayName("insert：course_id 可空（全局答疑），user_id 可空时按 NULL 绑定")
    void insertAllowsNullableColumns() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        LowConfidenceQueryRepository repository = new LowConfidenceQueryRepository(jdbcTemplate);
        LowConfidenceQueryRecord record = new LowConfidenceQueryRecord(
                "trace-q-2", null, null, "b".repeat(64),
                "预览", new BigDecimal("0.0000"), FallbackType.NONE);

        repository.insert(record);

        ArgumentCaptor<PreparedStatementSetter> setterCaptor =
                ArgumentCaptor.forClass(PreparedStatementSetter.class);
        verify(jdbcTemplate).update(eq(LowConfidenceQueryRepository.INSERT_SQL), setterCaptor.capture());
        PreparedStatement statement = mock(PreparedStatement.class);
        setterCaptor.getValue().setValues(statement);

        verify(statement).setObject(2, null, Types.BIGINT);
        verify(statement).setObject(3, null, Types.BIGINT);
        verify(statement).setString(7, "NONE");
    }

    @Test
    @DisplayName("insert：JDBC 异常向上抛，由 ChatService 捕获后只记 warn 不打断答疑（职责分离）")
    void insertPropagatesJdbcFailureForCallerToHandle() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(any(String.class), any(PreparedStatementSetter.class)))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("pg down"));
        LowConfidenceQueryRepository repository = new LowConfidenceQueryRepository(jdbcTemplate);
        LowConfidenceQueryRecord record = new LowConfidenceQueryRecord(
                "trace-q-3", 1L, 2L, "c".repeat(64), "预览",
                new BigDecimal("0.1000"), FallbackType.FAQ);

        org.springframework.dao.DataAccessResourceFailureException exception =
                org.junit.jupiter.api.Assertions.assertThrows(
                        org.springframework.dao.DataAccessResourceFailureException.class,
                        () -> repository.insert(record));
        assertEquals("pg down", exception.getMessage());
    }
}
