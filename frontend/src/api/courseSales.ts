import { apiRequest } from './http'
import type { CourseSalesStats } from './types'

/**
 * 教师端课程销售统计（M1.8，`Implements.md` §19 D-L-14）。
 *
 * `GET /api/v1/courses/{courseId}/sales/stats`：已支付订单数 / 已支付金额（分）/ 退款订单数。
 * 权限：TEACHER 本人课程 / OPERATOR / ADMIN（越权 403/2002，服务端兜底）。
 */
export function fetchCourseSalesStats(courseId: number): Promise<CourseSalesStats> {
  return apiRequest<CourseSalesStats>({
    url: `/courses/${courseId}/sales/stats`,
    method: 'GET'
  })
}
