package com.campuslearn.common.audit.service;

/**
 * 审计写入命令（只传业务事实，不传 Entity，避免跨模块耦合）。
 *
 * @param actorId    操作者用户 ID
 * @param actorRole  操作者角色
 * @param action     动作标识，如 USER_FREEZE / COURSE_OFF_SHELF / ORDER_REFUND
 * @param targetType 目标类型：USER/COURSE/ORDER/FAQ/DOCUMENT
 * @param targetId   目标 ID
 * @param before     变更前快照（用于哈希）
 * @param after      变更后快照（用于哈希）
 * @param success    是否成功
 */
public record AuditCommand(
        long actorId,
        String actorRole,
        String action,
        String targetType,
        String targetId,
        Object before,
        Object after,
        boolean success) {
}
