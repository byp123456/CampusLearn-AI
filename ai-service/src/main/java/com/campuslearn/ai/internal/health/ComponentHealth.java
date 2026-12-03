package com.campuslearn.ai.internal.health;

/**
 * 单组件健康探测结果。
 *
 * @param status  UP / DOWN
 * @param pgvector 已安装的 pgvector 扩展版本（postgres 组件专用，其余为 null）
 */
public record ComponentHealth(String status, String pgvector) {

    public static final String UP = "UP";
    public static final String DOWN = "DOWN";

    public static ComponentHealth up() {
        return new ComponentHealth(UP, null);
    }

    public static ComponentHealth up(String pgvectorVersion) {
        return new ComponentHealth(UP, pgvectorVersion);
    }

    public static ComponentHealth down() {
        return new ComponentHealth(DOWN, null);
    }

    public static ComponentHealth down(String pgvectorVersion) {
        return new ComponentHealth(DOWN, pgvectorVersion);
    }
}
