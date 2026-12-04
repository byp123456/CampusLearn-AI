package com.campuslearn.recommend.vo;

/**
 * 埋点上报响应（{@code Implements.md} v1.5 §7.2）：{@code ack=true} 表示服务端已受理
 * （幂等重复不计入 accepted），{@code accepted}/{@code duplicated} 分别给出本批落库条数与重复条数。
 *
 * @param ack        是否受理（恒 true：埋点失败只日志，不阻断客户端）
 * @param accepted   本批成功落库条数
 * @param duplicated 本批重复（eventId 已存在或批内重复）条数
 */
public record RecommendEventAckVO(boolean ack, int accepted, int duplicated) {
}
