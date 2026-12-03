package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

/**
 * {@code GET /internal/v1/health} 响应 {@code data}（{@code Implements.md} §11.3）。
 *
 * <p>组件明细按 v1.4 口径：{@code dashscope.configured/status}、{@code postgres.pgvector.status}、
 * {@code redis.status}，另有只加不删的兼容键（postgres/pgvector）。未知字段忽略，兼容契约演进。
 *
 * @param status     整体状态：{@code UP}/{@code DEGRADED}/{@code DOWN}
 * @param components 组件名 → 健康明细
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AiHealth(String status, Map<String, ComponentHealth> components) {

    /**
     * 单个组件状态对象。不同组件字段不同（configured/version/pgvector 等），全为可选。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ComponentHealth(String status, Boolean configured, String version, String pgvector) {
    }

    /** 读取指定组件状态（如 {@code redis}、{@code postgres.pgvector}）；组件缺省返回 null。 */
    public String componentStatus(String component) {
        ComponentHealth health = components == null ? null : components.get(component);
        return health == null ? null : health.status();
    }
}
