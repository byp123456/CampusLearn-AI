package com.campuslearn.recommend.service;

import com.campuslearn.recommend.dto.RecommendEventsRequest;
import com.campuslearn.recommend.vo.RecommendEventAckVO;

/**
 * 推荐埋点上报（M3 T3.5，{@code Implements.md} v1.5 §7.2 / REC-04 / D-M3-05）。
 *
 * <p>语义：eventId 唯一幂等（重复丢弃）；单批 ≤100；写失败只日志、不回滚、不阻断客户端
 * （P0 允许丢少量埋点，不引入 MQ）。
 */
public interface RecommendEventService {

    /**
     * 幂等写入一批推荐事件（≤100）。
     *
     * @param request 已通过 Bean Validation 的请求
     * @return {@code ack=true} + accepted/duplicated；写失败时 accepted/duplicated=0（仍 ack=true）
     */
    RecommendEventAckVO record(RecommendEventsRequest request);
}
