import { apiRequest, compactParams } from './http'
import type {
  AdminOrderListParams,
  AdminUserListParams,
  AdminUserRoleRequest,
  AdminUserSummary,
  AuditLogItem,
  AuditLogListParams,
  OrderDetail,
  OrderSummary,
  PageResult,
  RefundRequest,
  UserStatusUpdateRequest
} from './types'

/**
 * §10 管理端（F9/M1.6）。
 *
 * 契约核对（M1 后端已实现情况）：
 * - `GET /admin/users`、`PATCH /admin/users/{userId}/status`、`PATCH /admin/users/{userId}/role`：ADMIN；返回 `UserVO`；
 * - 角色变更不能改自己（403/2002），变更即吊销目标用户会话并写审计；
 * - `GET /admin/orders`、`POST /admin/orders/{orderId}/refund`：ADMIN；退款需 `confirm=true`；
 * - `GET /admin/audit-logs`：**后端尚未注册**（计划本周提供），页面按「未就绪」空态处理。
 */

/** §10.1 用户管理（ADMIN-01，ADMIN）：关键字/角色/状态 + 分页，返回脱敏 VO。 */
export function fetchAdminUsers(params: AdminUserListParams): Promise<PageResult<AdminUserSummary>> {
  return apiRequest<PageResult<AdminUserSummary>>({
    url: '/admin/users',
    method: 'GET',
    params: compactParams({
      keyword: params.keyword,
      role: params.role,
      status: params.status,
      page: params.page,
      pageSize: params.pageSize
    })
  })
}

/** §3.6 冻结/解冻/注销用户（USER-04，ADMIN）；返回更新后的用户 VO（含审计落库）。 */
export function updateUserStatus(
  userId: number,
  payload: UserStatusUpdateRequest
): Promise<AdminUserSummary> {
  return apiRequest<AdminUserSummary>({
    url: `/admin/users/${userId}/status`,
    method: 'PATCH',
    data: payload
  })
}

/**
 * M1.6 修改用户角色（ADMIN）：`role` 仅 STUDENT/TEACHER/OPERATOR/ADMIN。
 *
 * 后端不允许修改自己（403/2002）；同角色幂等返回 200；变更成功即吊销该用户会话。
 */
export function updateUserRole(
  userId: number,
  payload: AdminUserRoleRequest
): Promise<AdminUserSummary> {
  return apiRequest<AdminUserSummary>({
    url: `/admin/users/${userId}/role`,
    method: 'PATCH',
    data: payload
  })
}

/** §10.2 订单管理（ADMIN-01，ADMIN）：userId/courseId/status + 分页。 */
export function fetchAdminOrders(params: AdminOrderListParams): Promise<PageResult<OrderSummary>> {
  return apiRequest<PageResult<OrderSummary>>({
    url: '/admin/orders',
    method: 'GET',
    params: compactParams({
      userId: params.userId,
      courseId: params.courseId,
      status: params.status,
      page: params.page,
      pageSize: params.pageSize
    })
  })
}

/** §5.6 退款（ORDER-03，ADMIN）：`amountCent` ≤ 原额、`confirm=true`；返回订单详情。 */
export function refundOrder(orderId: number, payload: RefundRequest): Promise<OrderDetail> {
  return apiRequest<OrderDetail>({
    url: `/admin/orders/${orderId}/refund`,
    method: 'POST',
    data: payload
  })
}

/** §10.3 审计日志（ADMIN-01，ADMIN）—— 后端接口未就绪，调用会得到 404/3001。 */
export function fetchAuditLogs(params: AuditLogListParams): Promise<PageResult<AuditLogItem>> {
  return apiRequest<PageResult<AuditLogItem>>({
    url: '/admin/audit-logs',
    method: 'GET',
    params: compactParams({
      actorId: params.actorId,
      action: params.action,
      targetType: params.targetType,
      from: params.from,
      to: params.to,
      page: params.page,
      pageSize: params.pageSize
    })
  })
}
