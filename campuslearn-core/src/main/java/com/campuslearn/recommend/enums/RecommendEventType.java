package com.campuslearn.recommend.enums;

/**
 * 推荐埋点事件类型（{@code Implements.md} §17.3 RecommendEvent 冻结枚举）：
 * {@code EXPOSURE}（曝光）、{@code CLICK}（点击）、{@code DETAIL_VIEW}（详情浏览）。
 *
 * <p>非法值由 Jackson 反序列化失败映射为 400/1001；禁止静默丢弃。
 */
public enum RecommendEventType {

    EXPOSURE,
    CLICK,
    DETAIL_VIEW
}
