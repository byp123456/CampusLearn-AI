package com.campuslearn.ai.internal.health;

import com.campuslearn.ai.resilience.AiResilience;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.when;

/**
 * 健康聚合纯单元测试（Mockito 替换组件探测，只验证 UP/DEGRADED/DOWN 聚合与降级逻辑；
 * 真实 PG/Redis 行为由 {@link HealthControllerTest} 集成覆盖）。
 *
 * <p>T2.8：dashscope 组件只加不删地补 {@code circuitState}（CLOSED/OPEN/HALF_OPEN）与
 * {@code embeddingCircuitState}（embedding 熔断状态），不改变既有健康语义。
 */
@ExtendWith(MockitoExtension.class)
class HealthServiceTest {

    @Mock
    private PostgresHealthProbe postgresHealthProbe;
    @Mock
    private RedisHealthProbe redisHealthProbe;
    @Mock
    private DashScopeHealthProbe dashScopeHealthProbe;
    @Mock
    private AiResilience aiResilience;
    @InjectMocks
    private HealthService healthService;

    @Test
    @DisplayName("全部正常 → UP；dashscope 组件带熔断状态 CLOSED（只加不删）")
    void allComponentsUp() {
        when(postgresHealthProbe.check()).thenReturn(ComponentHealth.up("0.8.7"));
        when(redisHealthProbe.check()).thenReturn(ComponentHealth.up());
        when(dashScopeHealthProbe.isConfigured()).thenReturn(true);
        when(aiResilience.chatStateName()).thenReturn("CLOSED");
        when(aiResilience.embeddingStateName()).thenReturn("CLOSED");

        HealthResponse response = healthService.check();

        assertEquals("UP", response.status());
        assertEquals("UP", component(response, "postgres").get("status"));
        assertEquals("0.8.7", component(response, "postgres").get("pgvector"));
        assertEquals("UP", component(response, "redis").get("status"));
        assertEquals(true, component(response, "dashscope").get("configured"));
        assertEquals("CLOSED", component(response, "dashscope").get("circuitState"));
        assertEquals("CLOSED", component(response, "dashscope").get("embeddingCircuitState"));
    }

    @Test
    @DisplayName("熔断 OPEN/HALF_OPEN 反映到 dashscope.circuitState（不改变整体健康状态）")
    void circuitStateReflectedWithoutChangingOverallStatus() {
        when(postgresHealthProbe.check()).thenReturn(ComponentHealth.up("0.8.7"));
        when(redisHealthProbe.check()).thenReturn(ComponentHealth.up());
        when(dashScopeHealthProbe.isConfigured()).thenReturn(true);
        when(aiResilience.chatStateName()).thenReturn("OPEN");
        when(aiResilience.embeddingStateName()).thenReturn("HALF_OPEN");

        HealthResponse response = healthService.check();

        assertEquals("UP", response.status(), "熔断 OPEN 不应把组件探活整体标 DOWN（答疑自动兜底）");
        assertEquals("OPEN", component(response, "dashscope").get("circuitState"));
        assertEquals("HALF_OPEN", component(response, "dashscope").get("embeddingCircuitState"));
    }

    @Test
    @DisplayName("PostgreSQL 探测异常 → postgres DOWN、整体 DOWN，Redis 不受影响")
    void postgresDownMarksOverallDown() {
        when(postgresHealthProbe.check()).thenThrow(new IllegalStateException("connection refused"));
        when(redisHealthProbe.check()).thenReturn(ComponentHealth.up());
        when(dashScopeHealthProbe.isConfigured()).thenReturn(true);
        when(aiResilience.chatStateName()).thenReturn("CLOSED");
        when(aiResilience.embeddingStateName()).thenReturn("CLOSED");

        HealthResponse response = healthService.check();

        assertEquals("DOWN", response.status());
        assertEquals("DOWN", component(response, "postgres").get("status"));
        assertEquals("UP", component(response, "redis").get("status"));
    }

    @Test
    @DisplayName("Redis 探测异常 → redis DOWN、整体 DOWN")
    void redisDownMarksOverallDown() {
        when(postgresHealthProbe.check()).thenReturn(ComponentHealth.up("0.8.7"));
        when(redisHealthProbe.check()).thenThrow(new IllegalStateException("redis down"));
        when(dashScopeHealthProbe.isConfigured()).thenReturn(true);
        when(aiResilience.chatStateName()).thenReturn("CLOSED");
        when(aiResilience.embeddingStateName()).thenReturn("CLOSED");

        HealthResponse response = healthService.check();

        assertEquals("DOWN", response.status());
        assertEquals("DOWN", component(response, "redis").get("status"));
        assertEquals("UP", component(response, "postgres").get("status"));
    }

    @Test
    @DisplayName("DashScope 未配置（仅降级）→ 整体 DEGRADED、dashscope UNCONFIGURED")
    void dashscopeUnconfiguredMarksDegraded() {
        when(postgresHealthProbe.check()).thenReturn(ComponentHealth.up("0.8.7"));
        when(redisHealthProbe.check()).thenReturn(ComponentHealth.up());
        when(dashScopeHealthProbe.isConfigured()).thenReturn(false);
        when(aiResilience.chatStateName()).thenReturn("CLOSED");
        when(aiResilience.embeddingStateName()).thenReturn("CLOSED");

        HealthResponse response = healthService.check();

        assertEquals("DEGRADED", response.status());
        assertEquals(false, component(response, "dashscope").get("configured"));
        assertEquals("UNCONFIGURED", component(response, "dashscope").get("status"));
        assertFalse(response.status().equals("DOWN"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> component(HealthResponse response, String name) {
        return (Map<String, Object>) response.components().get(name);
    }
}
