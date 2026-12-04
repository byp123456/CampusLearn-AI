package com.campuslearn.ai.quality;

import com.campuslearn.ai.fallback.FallbackType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * M3 T3.7 {@link LowConfidenceQualityRepository} 单测：动态 WHERE 只拼固定片段、参数按
 * PreparedStatement 顺序绑定、id DESC 稳定分页（真实 PG EXPLAIN/分页行为由
 * {@code QualityApiContractTest} 与 {@code QualityExplainTest} 覆盖）。
 */
class LowConfidenceQualityRepositoryTest {

    @SuppressWarnings("unchecked")
    private static JdbcTemplate mockJdbcTemplate() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());
        return jdbcTemplate;
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("findPage 无过滤：SQL 仅固定片段 + ORDER BY id DESC LIMIT/OFFSET；参数为 [pageSize, offset]")
    void findPageWithoutFilters() {
        JdbcTemplate jdbcTemplate = mockJdbcTemplate();
        LowConfidenceQualityRepository repository = new LowConfidenceQualityRepository(jdbcTemplate);

        repository.findPage(new LowConfidenceQueryFilter(null, null, null, null), 10, 20);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());
        String sql = sqlCaptor.getValue();
        assertTrue(sql.startsWith(LowConfidenceQualityRepository.SELECT_PAGE_PREFIX), sql);
        assertTrue(sql.contains("WHERE 1 = 1"), sql);
        assertTrue(sql.endsWith("ORDER BY id DESC LIMIT ? OFFSET ?"), sql);
        assertEquals(List.of(10, 20), List.of(argsCaptor.getValue()));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("findPage 全过滤：created_at 上下界 + course_id + fallback_type 依次绑定，无用户输入拼接")
    void findPageWithAllFilters() {
        JdbcTemplate jdbcTemplate = mockJdbcTemplate();
        LowConfidenceQualityRepository repository = new LowConfidenceQualityRepository(jdbcTemplate);
        LocalDateTime from = LocalDateTime.of(2026, 12, 4, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 12, 4, 23, 59);

        repository.findPage(new LowConfidenceQueryFilter(20001L, FallbackType.FAQ, from, to), 5, 0);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());
        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("AND created_at >= ?"), sql);
        assertTrue(sql.contains("AND created_at <= ?"), sql);
        assertTrue(sql.contains("AND course_id = ?"), sql);
        assertTrue(sql.contains("AND fallback_type = ?"), sql);
        assertEquals(from, argsCaptor.getValue()[0]);
        assertEquals(to, argsCaptor.getValue()[1]);
        assertEquals(20001L, argsCaptor.getValue()[2]);
        assertEquals("FAQ", argsCaptor.getValue()[3]);
        assertEquals(5, argsCaptor.getValue()[4]);
        assertEquals(0, argsCaptor.getValue()[5]);
    }

    @Test
    @DisplayName("count 区间过滤：fallbackCount 口径（仅 created_at 区间，无课程/类型维度）")
    void countUsesRangeFilters() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(7L);
        LowConfidenceQualityRepository repository = new LowConfidenceQualityRepository(jdbcTemplate);
        LocalDateTime from = LocalDateTime.of(2026, 12, 4, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 12, 4, 12, 0);

        long total = repository.count(LowConfidenceQueryFilter.range(from, to));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForObject(sqlCaptor.capture(), eq(Long.class), argsCaptor.capture());
        assertEquals(7L, total);
        assertTrue(sqlCaptor.getValue().startsWith(LowConfidenceQualityRepository.SELECT_COUNT_PREFIX),
                sqlCaptor.getValue());
        assertEquals(from, argsCaptor.getValue()[0]);
        assertEquals(to, argsCaptor.getValue()[1]);
    }

    @Test
    @DisplayName("count 无过滤：不退化为无 LIMIT 全量列表查询（只返回 COUNT(*)）")
    void countWithoutFilters() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(0L);
        LowConfidenceQualityRepository repository = new LowConfidenceQualityRepository(jdbcTemplate);

        assertEquals(0L, repository.count(LowConfidenceQueryFilter.range(null, null)));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForObject(sqlCaptor.capture(), eq(Long.class), any(Object[].class));
        assertEquals(LowConfidenceQualityRepository.SELECT_COUNT_PREFIX + " WHERE 1 = 1",
                sqlCaptor.getValue());
    }
}
