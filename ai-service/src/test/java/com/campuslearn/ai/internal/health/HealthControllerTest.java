package com.campuslearn.ai.internal.health;

import com.campuslearn.ai.config.InternalSignProperties;
import com.campuslearn.ai.resilience.AiResilience;
import com.campuslearn.ai.support.InternalSignTestSupport;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /internal/v1/health} 集成测试（真实 PG test 库 + 真实 Redis db1 + 假 DASHSCOPE_API_KEY）。
 *
 * <p>契约 {@code Implements.md} §11.3 v1.4：成功响应为 §1.2 包裹，data 含 status/components；
 * postgres(+pgvector 0.8.7)/redis 真实探测，dashscope 仅检查配置存在（不调用外网）。
 * T2.8 只加不删地补 {@code dashscope.circuitState}/{@code embeddingCircuitState}。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HealthControllerTest {

    private static final String TRACE_ID = "trace-health-0001";
    private static final String PATH = "/internal/v1/health";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private InternalSignProperties signProperties;
    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @AfterEach
    void resetCircuits() {
        circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER).reset();
        circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER).reset();
    }

    @Test
    @DisplayName("health 200：postgres.pgvector=0.8.7、redis UP、dashscope.configured=true/circuitState=CLOSED、整体 UP")
    void healthReturnsUpComponents() throws Exception {
        mockMvc.perform(signedHealthRequest(TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string(InternalSignTestSupport.HEADER_TRACE, TRACE_ID))
                // §1.2 统一包裹
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("OK"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                // §11.3 v1.4 data 结构
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.components.postgres.status").value("UP"))
                .andExpect(jsonPath("$.data.components.postgres.pgvector").value("0.8.7"))
                .andExpect(jsonPath("$.data.components.redis.status").value("UP"))
                .andExpect(jsonPath("$.data.components.dashscope.configured").value(true))
                .andExpect(jsonPath("$.data.components.dashscope.status").value("UP"))
                // T2.8 只加不删：熔断状态（CLOSED/OPEN/HALF_OPEN）
                .andExpect(jsonPath("$.data.components.dashscope.circuitState").value("CLOSED"))
                .andExpect(jsonPath("$.data.components.dashscope.embeddingCircuitState").value("CLOSED"))
                // v1.4 兼容字段（与 postgres.pgvector 同值）
                .andExpect(jsonPath("$.data.components.pgvector.status").value("UP"))
                .andExpect(jsonPath("$.data.components['postgres.pgvector'].status").value("UP"));
    }

    @Test
    @DisplayName("熔断 OPEN 时 health 仍 200，dashscope.circuitState=OPEN（不拖垮整体健康）")
    void circuitOpenReflectedInHealth() throws Exception {
        circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER)
                .transitionToOpenState();
        // HALF_OPEN 只能由 OPEN 迁移（Resilience4j 状态机约束）
        circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER)
                .transitionToOpenState();
        circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER)
                .transitionToHalfOpenState();

        mockMvc.perform(signedHealthRequest(TRACE_ID + "-open"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.components.dashscope.circuitState").value("OPEN"))
                .andExpect(jsonPath("$.data.components.dashscope.embeddingCircuitState").value("HALF_OPEN"));
        // 与 CircuitBreaker.State 对齐（防字符串漂移）
        assertEquals(CircuitBreaker.State.OPEN,
                circuitBreakerRegistry.circuitBreaker(AiResilience.CHAT_CIRCUIT_BREAKER).getState());
        assertEquals(CircuitBreaker.State.HALF_OPEN,
                circuitBreakerRegistry.circuitBreaker(AiResilience.EMBEDDING_CIRCUIT_BREAKER).getState());
    }

    private MockHttpServletRequestBuilder signedHealthRequest(String traceId) {
        MockHttpServletRequestBuilder request = get(PATH);
        InternalSignTestSupport.signed(request, "GET", PATH, null, new byte[0],
                signProperties.getSecret(), InternalSignTestSupport.DEFAULT_CALLER,
                System.currentTimeMillis(), InternalSignTestSupport.newNonce(), traceId);
        return request;
    }
}
