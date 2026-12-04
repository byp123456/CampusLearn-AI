package com.campuslearn.recommend.dto;

import com.campuslearn.recommend.enums.RecommendEventType;
import com.campuslearn.recommend.enums.RecommendScene;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 埋点批量上报请求（{@code Implements.md} §7.2，REC-04 / D-M3-05）。
 *
 * <p>校验口径：
 * <ul>
 *   <li>单批 1–100 条（契约 §7.2「单批上限 100」）；</li>
 *   <li>{@code eventId} 非空且 ≤64（事件唯一键，服务端幂等）；</li>
 *   <li>{@code scene}/{@code event} 必须是冻结枚举（非法由 Jackson 映射 400/1001）；</li>
 *   <li>{@code position} 可选，1-based 曝光位置；{@code clientTs} 可选（±5 分钟容忍，超出仍记录）。</li>
 * </ul>
 */
public record RecommendEventsRequest(
        @NotEmpty(message = "events 不能为空")
        @Size(max = 100, message = "单批最多 100 条事件")
        List<@Valid @NotNull RecommendEventItem> events) {
}
