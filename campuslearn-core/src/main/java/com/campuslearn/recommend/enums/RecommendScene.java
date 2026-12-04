package com.campuslearn.recommend.enums;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;

/**
 * 推荐场景（{@code Implements.md} §7.1 冻结枚举）：
 * {@code HOME}（课程中心首页）、{@code COURSE_DETAIL}（课程详情相关课程）、
 * {@code LEARNING}（学习页相似推荐）。
 *
 * <p>非法值 → 1001（契约 §14），禁止静默按 HOME 处理。
 */
public enum RecommendScene {

    HOME,
    COURSE_DETAIL,
    LEARNING;

    /** 解析查询参数；空白/未知值抛 1001（Controller 只做校验与路由，语义解析在 Service/枚举内）。 */
    public static RecommendScene parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scene 必填（HOME/COURSE_DETAIL/LEARNING）");
        }
        try {
            return RecommendScene.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "scene 仅支持 HOME/COURSE_DETAIL/LEARNING");
        }
    }
}
