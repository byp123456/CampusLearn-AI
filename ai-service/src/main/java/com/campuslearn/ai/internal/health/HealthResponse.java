package com.campuslearn.ai.internal.health;

/**
 * 内部健康检查 data 结构（契约 {@code Implements.md} §11.3 v1.4；成功响应外层为 §1.2 包裹）。
 *
 * <pre>
 * data: {
 *   "status": "UP",                       // UP / DEGRADED / DOWN
 *   "components": {
 *     "postgres":          {"status": "UP", "pgvector": "0.8.7"},
 *     "postgres.pgvector": {"status": "UP"},                    // v1.4 契约键
 *     "pgvector":          {"status": "UP", "version": "0.8.7"},// v1.4 兼容字段
 *     "redis":             {"status": "UP"},
 *     "dashscope":         {"configured": true, "status": "UP"}
 *   }
 * }
 * </pre>
 *
 * <p>路由：HTTP 恒为 200（供业务侧熔断探测）；组件 DOWN → 整体 DOWN，
 * 仅 DashScope 未配置/不可用且 PG/Redis 正常 → 整体 DEGRADED（答疑走兜底，不拖垮主站）。
 */
public record HealthResponse(String status, java.util.Map<String, Object> components) {

    public static final String UP = "UP";
    public static final String DEGRADED = "DEGRADED";
    public static final String DOWN = "DOWN";
    public static final String UNCONFIGURED = "UNCONFIGURED";
}
