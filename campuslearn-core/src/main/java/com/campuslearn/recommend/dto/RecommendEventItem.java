package com.campuslearn.recommend.dto;

import com.campuslearn.recommend.enums.RecommendEventType;
import com.campuslearn.recommend.enums.RecommendScene;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/**
 * 单条推荐埋点（{@code Implements.md} §7.2 请求体 events[] 元素）。
 *
 * @param eventId  客户端生成的事件 ID（非空、≤64；服务端唯一索引幂等）
 * @param courseId 课程 ID（&gt;0）
 * @param event    事件类型（EXPOSURE/CLICK/DETAIL_VIEW）
 * @param scene    推荐场景（HOME/COURSE_DETAIL/LEARNING）
 * @param position 曝光位置（1-based，可空）
 * @param clientTs 客户端时间（可空；与服务端偏差超出 ±5 分钟仍记录，只日志）
 */
public record RecommendEventItem(
        @NotBlank(message = "eventId 不能为空")
        @Size(max = 64, message = "eventId 长度不能超过 64")
        String eventId,

        @NotNull(message = "courseId 不能为空")
        @Positive(message = "courseId 必须为正整数")
        Long courseId,

        @NotNull(message = "event 不能为空")
        RecommendEventType event,

        @NotNull(message = "scene 不能为空")
        RecommendScene scene,

        @Positive(message = "position 必须为正整数")
        Integer position,

        OffsetDateTime clientTs) {
}
