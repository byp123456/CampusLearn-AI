package com.campuslearn.ai.internal.health;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL + pgvector 健康探测：{@code SELECT 1} + 读取 vector 扩展版本。
 *
 * <p>探测失败抛异常，由 {@link HealthService} 捕获并标记 DOWN（不向前端/业务侧泄露连接串）。
 */
@Slf4j
@Component
public class PostgresHealthProbe {

    private static final String PING_SQL = "SELECT 1";
    private static final String PGVECTOR_VERSION_SQL =
            "SELECT extversion FROM pg_extension WHERE extname = 'vector'";

    private final JdbcTemplate jdbcTemplate;

    public PostgresHealthProbe(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * @return postgres 组件状态（UP 时携带 pgvector 扩展版本，如 0.8.7）
     */
    public ComponentHealth check() {
        Integer ping = jdbcTemplate.queryForObject(PING_SQL, Integer.class);
        if (ping == null || ping != 1) {
            log.warn("postgres health probe: SELECT 1 returned unexpected result");
            return ComponentHealth.down();
        }
        String pgvectorVersion = jdbcTemplate.queryForObject(PGVECTOR_VERSION_SQL, String.class);
        if (pgvectorVersion == null || pgvectorVersion.isBlank()) {
            log.warn("postgres health probe: pgvector extension is not installed");
            return ComponentHealth.down();
        }
        return ComponentHealth.up(pgvectorVersion);
    }
}
