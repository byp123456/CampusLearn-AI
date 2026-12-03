package com.campuslearn.ai.rag.retrieval;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 相似度/置信度舍入（契约 §11.6「余弦相似度 0–1，保留 4 位小数」；§8.2「confidence=round(top1, 2)」）。
 *
 * <p>统一 HALF_UP 口径，避免不同调用点各自 {@code Math.round} 产生不一致；异常值（NaN/Inf）
 * 归零，负值按契约 0–1 区间钳制为 0（余弦相似度理论上可能为负，接口语义不允许）。
 */
public final class Similarity {

    /** 检索响应 similarity 小数位（§11.6）。 */
    public static final int SIMILARITY_SCALE = 4;
    /** 答疑 confidence 小数位（§8.2）。 */
    public static final int CONFIDENCE_SCALE = 2;

    private Similarity() {
    }

    public static BigDecimal round4(double similarity) {
        return round(similarity, SIMILARITY_SCALE);
    }

    public static BigDecimal round2(double confidence) {
        return round(confidence, CONFIDENCE_SCALE);
    }

    static BigDecimal round(double value, int scale) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return BigDecimal.ZERO.setScale(scale);
        }
        double clamped = Math.max(0.0d, Math.min(1.0d, value));
        BigDecimal rounded = BigDecimal.valueOf(clamped).setScale(scale, RoundingMode.HALF_UP);
        return rounded.signum() == 0 ? BigDecimal.ZERO.setScale(scale) : rounded;
    }
}
