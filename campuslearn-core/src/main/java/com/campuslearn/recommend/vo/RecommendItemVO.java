package com.campuslearn.recommend.vo;

import com.campuslearn.recommend.enums.ReasonType;

import java.math.BigDecimal;

/**
 * 推荐列表单项（{@code Implements.md} v1.5 §7.1 冻结字段）。
 *
 * @param courseId   课程 ID
 * @param title      标题
 * @param coverUrl   封面（可空）
 * @param priceCent  价格（分）
 * @param reason     规则理由（可展示；只陈述标签/热门/相似事实，不承诺学习效果）
 * @param reasonType 理由类型（M3 只用 RULE_TAG/RULE_HOT/SIMILAR_COURSE）
 * @param score      规则分数（0–1，保留 2 位小数）
 */
public record RecommendItemVO(
        long courseId,
        String title,
        String coverUrl,
        int priceCent,
        String reason,
        ReasonType reasonType,
        BigDecimal score) {
}
