package com.campuslearn.recommend.enums;

/**
 * 推荐理由类型（{@code Implements.md} §17.3 ReasonType 冻结枚举；M3 推荐实际只使用前三个）。
 *
 * <p>M3 口径（D-M3-02/03/04）：
 * <ul>
 *   <li>{@code RULE_TAG}：兴趣标签交并比命中（冷启动）/行为标签命中；</li>
 *   <li>{@code RULE_HOT}：热门课程/同专业热门回退（无标签、候选不足补齐）；</li>
 *   <li>{@code SIMILAR_COURSE}：学习画像 recentCourseIds/tagWeights/category 相似的课程；</li>
 *   <li>{@code ITEM_CF} / {@code LLM_EXPLAIN}：保留在冻结枚举中，M3 <b>不使用</b>——
 *       LLM 只通过 {@code explainText} 解释，不改 reasonType（REC-03）。</li>
 * </ul>
 */
public enum ReasonType {

    RULE_TAG,
    RULE_HOT,
    SIMILAR_COURSE,
    ITEM_CF,
    LLM_EXPLAIN
}
