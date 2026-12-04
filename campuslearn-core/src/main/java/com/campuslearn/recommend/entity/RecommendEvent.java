package com.campuslearn.recommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.campuslearn.recommend.enums.RecommendEventType;
import com.campuslearn.recommend.enums.RecommendScene;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 推荐埋点事件实体（表 {@code recommend_events}，V12；{@code Implements.md} §7.2 / M3 Spec §5.1）。
 *
 * <p>只增不删；{@code eventId} 唯一索引保证幂等（重复事件丢弃）。Entity 禁止出 Controller/VO。
 */
@Getter
@Setter
@TableName("recommend_events")
public class RecommendEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 客户端生成的事件 ID（≤64，唯一索引）。 */
    private String eventId;

    private Long userId;

    private Long courseId;

    private RecommendScene scene;

    /** 列名 {@code event}（MySQL 非保留字；插入 SQL 用反引号包裹）。 */
    private RecommendEventType event;

    /** 1-based 曝光位置（可空）。 */
    private Integer position;

    /** 客户端时间（可空；±5 分钟容忍，超出仍记录）。 */
    private LocalDateTime clientTs;

    /** 服务端时间（数据库默认 CURRENT_TIMESTAMP(3)）。 */
    private LocalDateTime createdAt;
}
