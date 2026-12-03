package com.campuslearn.ai.internal.health;

import com.campuslearn.ai.resilience.AiResilience;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 内部健康检查聚合：postgres(+pgvector) / redis / dashscope(configured + circuitState)。
 *
 * <p>聚合规则（{@code Implements.md} §11.3 v1.4）：
 * <ul>
 *   <li>PG 或 Redis DOWN → 整体 DOWN（组件状态标 DOWN）；</li>
 *   <li>PG/Redis 正常、仅 DashScope 未配置 → 整体 DEGRADED，dashscope.status=UNCONFIGURED；</li>
 *   <li>全部正常 → 整体 UP。</li>
 * </ul>
 *
 * <p>T2.8「只加不删」补充 dashscope 组件字段：
 * {@code circuitState}（dashscope-chat 熔断状态）与 {@code embeddingCircuitState}
 * （dashscope-embedding 熔断状态），取值 CLOSED/OPEN/HALF_OPEN；熔断 OPEN 不改变组件探活语义
 * （答疑自动兜底），整体健康状态仍由 PG/Redis/凭据配置决定。
 *
 * <p>单组件异常只降级该组件，不影响其他组件探测；HTTP 始终 200，由 status 字段区分。
 */
@Slf4j
@Service
public class HealthService {

    private final PostgresHealthProbe postgresHealthProbe;
    private final RedisHealthProbe redisHealthProbe;
    private final DashScopeHealthProbe dashScopeHealthProbe;
    private final AiResilience aiResilience;

    public HealthService(PostgresHealthProbe postgresHealthProbe,
                         RedisHealthProbe redisHealthProbe,
                         DashScopeHealthProbe dashScopeHealthProbe,
                         AiResilience aiResilience) {
        this.postgresHealthProbe = postgresHealthProbe;
        this.redisHealthProbe = redisHealthProbe;
        this.dashScopeHealthProbe = dashScopeHealthProbe;
        this.aiResilience = aiResilience;
    }

    public HealthResponse check() {
        ComponentHealth postgres = checkQuietly("postgres", postgresHealthProbe::check);
        ComponentHealth redis = checkQuietly("redis", redisHealthProbe::check);
        boolean dashscopeConfigured = dashScopeHealthProbe.isConfigured();
        String dashscopeStatus = dashscopeConfigured
                ? HealthResponse.UP : HealthResponse.UNCONFIGURED;

        Map<String, Object> components = new LinkedHashMap<>();
        components.put("postgres", postgresComponent(postgres));
        // v1.4 契约键 components["postgres.pgvector"]（与 postgres.pgvector 同值）
        Map<String, Object> postgresPgvector = new LinkedHashMap<>();
        postgresPgvector.put("status", postgres.status());
        components.put("postgres.pgvector", postgresPgvector);
        // v1.4 兼容字段 components.pgvector（保留一个迭代周期）
        Map<String, Object> pgvectorCompat = new LinkedHashMap<>();
        pgvectorCompat.put("status", postgres.status());
        if (postgres.pgvector() != null) {
            pgvectorCompat.put("version", postgres.pgvector());
        }
        components.put("pgvector", pgvectorCompat);
        Map<String, Object> redisComponent = new LinkedHashMap<>();
        redisComponent.put("status", redis.status());
        components.put("redis", redisComponent);
        Map<String, Object> dashscope = new LinkedHashMap<>();
        dashscope.put("configured", dashscopeConfigured);
        dashscope.put("status", dashscopeStatus);
        // T2.8 只加不删：熔断状态（CLOSED/OPEN/HALF_OPEN），供业务侧/运维判断降级原因
        dashscope.put("circuitState", aiResilience.chatStateName());
        dashscope.put("embeddingCircuitState", aiResilience.embeddingStateName());
        components.put("dashscope", dashscope);

        String overall;
        if (HealthResponse.DOWN.equals(postgres.status()) || HealthResponse.DOWN.equals(redis.status())) {
            overall = HealthResponse.DOWN;
        } else if (!dashscopeConfigured) {
            overall = HealthResponse.DEGRADED;
        } else {
            overall = HealthResponse.UP;
        }
        return new HealthResponse(overall, components);
    }

    private Map<String, Object> postgresComponent(ComponentHealth postgres) {
        Map<String, Object> component = new LinkedHashMap<>();
        component.put("status", postgres.status());
        component.put("pgvector", postgres.pgvector());
        return component;
    }

    private ComponentHealth checkQuietly(String component, ComponentCheck check) {
        try {
            ComponentHealth result = check.run();
            return result != null ? result : ComponentHealth.down();
        } catch (RuntimeException e) {
            // 健康检查必须吞掉单组件异常并标 DOWN；记录异常类型便于排障，不打印连接串/密钥
            log.warn("health component {} is DOWN: {}", component, e.getClass().getSimpleName());
            return ComponentHealth.down();
        }
    }

    @FunctionalInterface
    private interface ComponentCheck {
        ComponentHealth run();
    }
}
