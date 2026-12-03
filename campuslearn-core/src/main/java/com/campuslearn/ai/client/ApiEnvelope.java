package com.campuslearn.ai.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 内部接口统一响应包裹（{@code Implements.md} §1.2）：{@code {code, message, data, traceId}}。
 *
 * <p>仅客户端内部使用；错误体多出的 {@code errors[]} 等字段忽略（只加不删兼容）。
 *
 * @param code    0 成功；非 0 业务/内部错误码
 * @param message 可读信息
 * @param data    业务数据
 * @param traceId 全链路追踪 ID
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record ApiEnvelope<T>(int code, String message, T data, String traceId) {
}
