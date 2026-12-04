package com.campuslearn.recommend.service;

import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.security.CurrentUser;
import com.campuslearn.common.security.UserPrincipal;
import com.campuslearn.common.trace.TraceContext;
import com.campuslearn.config.TimeZoneConfig;
import com.campuslearn.recommend.dto.RecommendEventItem;
import com.campuslearn.recommend.dto.RecommendEventsRequest;
import com.campuslearn.recommend.entity.RecommendEvent;
import com.campuslearn.recommend.mapper.RecommendEventMapper;
import com.campuslearn.recommend.vo.RecommendEventAckVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 埋点上报实现（M3 T3.5 / D-M3-05）。
 *
 * <p>关键实现：
 * <ul>
 *   <li><b>幂等</b>：一条多值 {@code INSERT IGNORE}，唯一索引 {@code uk_recommend_events_event_id}
 *       收敛重复 eventId（含批内重复与并发重复），accepted=实际插入数、duplicated=提交数-accepted；</li>
 *   <li><b>不阻塞</b>：无事务、单条 SQL；写失败只 warn 并返回 ack=true（P0 允许丢埋点）；</li>
 *   <li><b>时间容忍</b>：clientTs 可空；与服务端偏差超过 ±5 分钟仍记录，仅 warn（不拒绝、不丢弃）；</li>
 *   <li><b>校验</b>：单批 ≤100、eventId 非空 ≤64、scene/event 枚举由 Bean Validation 完成；
 *       Service 再做一次防御性校验（防止绕过 Controller 的内部调用）。</li>
 * </ul>
 */
@Slf4j
@Service
public class RecommendEventServiceImpl implements RecommendEventService {

    /** 契约 §7.2：单批上限 100。 */
    static final int MAX_BATCH_SIZE = 100;
    /** 契约 §7.2：eventId ≤64。 */
    static final int MAX_EVENT_ID_LENGTH = 64;
    /** 客户端时间容忍窗口（契约 §7.2：±5 分钟；超出只日志，仍记录）。 */
    static final Duration CLIENT_TS_TOLERANCE = Duration.ofMinutes(5);

    private final RecommendEventMapper recommendEventMapper;

    public RecommendEventServiceImpl(RecommendEventMapper recommendEventMapper) {
        this.recommendEventMapper = recommendEventMapper;
    }

    @Override
    public RecommendEventAckVO record(RecommendEventsRequest request) {
        UserPrincipal user = CurrentUser.get();
        List<RecommendEventItem> items = request == null ? null : request.events();
        validate(items);
        List<RecommendEvent> events = toEntities(user.userId(), items);
        int outOfTolerance = logClientTsOutOfTolerance(events);
        if (outOfTolerance > 0) {
            log.info("recommend events client ts out of tolerance traceId={} userId={} count={} (still recorded)",
                    TraceContext.currentTraceId(), user.userId(), outOfTolerance);
        }
        try {
            int inserted = recommendEventMapper.insertIgnoreBatch(events);
            int accepted = Math.max(0, Math.min(inserted, events.size()));
            int duplicated = events.size() - accepted;
            log.info("recommend events recorded traceId={} userId={} submitted={} accepted={} duplicated={}",
                    TraceContext.currentTraceId(), user.userId(), events.size(), accepted, duplicated);
            return new RecommendEventAckVO(true, accepted, duplicated);
        } catch (RuntimeException ex) {
            // P0：埋点写失败只日志，不回滚、不阻断客户端（D-M3-05 登记；后续可观测告警）
            log.warn("recommend events write failed traceId={} userId={} submitted={} error={}",
                    TraceContext.currentTraceId(), user.userId(), events.size(), ex.getClass().getSimpleName());
            return new RecommendEventAckVO(true, 0, 0);
        }
    }

    private static void validate(List<RecommendEventItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "events 不能为空");
        }
        if (items.size() > MAX_BATCH_SIZE) {
            throw new BizException(ErrorCode.PARAM_INVALID, "单批最多 " + MAX_BATCH_SIZE + " 条事件");
        }
        for (RecommendEventItem item : items) {
            if (item == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "events 元素不能为空");
            }
            String eventId = item.eventId() == null ? "" : item.eventId().trim();
            if (eventId.isEmpty() || eventId.length() > MAX_EVENT_ID_LENGTH) {
                throw new BizException(ErrorCode.PARAM_INVALID, "eventId 必填且长度 ≤" + MAX_EVENT_ID_LENGTH);
            }
            if (item.courseId() == null || item.courseId() <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
            }
            if (item.event() == null || item.scene() == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "event/scene 必填");
            }
        }
    }

    private static List<RecommendEvent> toEntities(long userId, List<RecommendEventItem> items) {
        List<RecommendEvent> events = new ArrayList<>(items.size());
        for (RecommendEventItem item : items) {
            RecommendEvent event = new RecommendEvent();
            event.setEventId(item.eventId().trim());
            event.setUserId(userId);
            event.setCourseId(item.courseId());
            event.setScene(item.scene());
            event.setEvent(item.event());
            event.setPosition(item.position());
            event.setClientTs(toLocalDateTime(item.clientTs()));
            events.add(event);
        }
        return events;
    }

    /** 客户端时间转服务端时区本地时间（契约 §1.9：接口时间统一 Asia/Shanghai 落库）。 */
    private static LocalDateTime toLocalDateTime(OffsetDateTime clientTs) {
        return clientTs == null ? null : clientTs.atZoneSameInstant(TimeZoneConfig.SERVER_ZONE).toLocalDateTime();
    }

    /** 统计客户端时间超出 ±5 分钟的条数（仅日志；超出仍记录）。 */
    private static int logClientTsOutOfTolerance(List<RecommendEvent> events) {
        LocalDateTime now = LocalDateTime.now(TimeZoneConfig.SERVER_ZONE);
        int count = 0;
        for (RecommendEvent event : events) {
            if (event.getClientTs() == null) {
                continue;
            }
            Duration delta = Duration.between(event.getClientTs(), now).abs();
            if (delta.compareTo(CLIENT_TS_TOLERANCE) > 0) {
                count++;
            }
        }
        return count;
    }
}
